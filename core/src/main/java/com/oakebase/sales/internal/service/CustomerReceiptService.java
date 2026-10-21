package com.oakebase.sales.internal.service;

import com.oakebase.accounting.api.command.JournalCommand;
import com.oakebase.accounting.api.command.JournalLineCommand;
import com.oakebase.accounting.api.command.SettlementCommand;
import com.oakebase.accounting.api.command.SettlementService;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.PartyType;
import com.oakebase.accounting.api.type.PostingContext;
import com.oakebase.accounting.api.type.SourceDocType;
import com.oakebase.accounting.api.view.Determination;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.accounting.api.view.SettledDocumentView;
import com.oakebase.customer.api.view.CustomerSummary;
import com.oakebase.organization.api.view.LocationView;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.jdbc.DocumentKeyset;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.sequence.SequenceRef;
import com.oakebase.platform.api.sequence.SequenceService;
import com.oakebase.platform.api.web.Cursor;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.sales.api.type.PaidDocumentType;
import com.oakebase.sales.internal.domain.CustomerReceipt;
import com.oakebase.sales.internal.domain.SalesInvoice;
import com.oakebase.sales.internal.permission.SalesPermission;
import com.oakebase.sales.internal.persistence.CustomerReceiptRepository;
import com.oakebase.sales.internal.persistence.SalesInvoiceRepository;
import com.oakebase.sales.internal.service.command.ApplyReceiptCommand;
import com.oakebase.sales.internal.service.command.RecordCustomerReceiptCommand;
import com.oakebase.sales.internal.web.view.ReceiptAllocationResponse;
import com.oakebase.sales.internal.web.view.CustomerReceiptResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.Optional;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.oakebase.sales.internal.error.SalesError.CUSTOMER_RECEIPT_NOT_FOUND;
import static com.oakebase.sales.internal.error.SalesError.PAID_DOCUMENT_NOT_FOUND;
import static com.oakebase.sales.internal.error.SalesError.PAID_DOCUMENT_NOT_PAYABLE;
import static com.oakebase.sales.internal.error.SalesError.RECEIPT_ALLOCATIONS_EXCEED_AMOUNT;
import static com.oakebase.sales.internal.error.SalesError.RECEIPT_ALLOCATION_NOT_FOUND;

/**
 * The transaction boundary for {@link CustomerReceipt} — mirrors
 * {@code purchasing.SupplierPaymentService} exactly, AR's debit-normal side standing in for AP's
 * credit-normal one. No lines, no lock on the receipt's own write ({@code AR_CONTROL} is a control
 * account summed over independent append-only lines, not a row two receipts could race on). One
 * command, two steps in one transaction (rule 6): {@code Dr Cash-or-Bank / Cr AR_CONTROL} for the whole amount, then match
 * that money to the invoices the caller named, if any ({@link SettlementService#settle}, which takes the locks that need
 * taking - on the invoices' entries and lines, not on this receipt). A receipt that names none is an advance: all of it a
 * credit on the customer's account until it is applied ({@link #apply}) - and any match can be taken back ({@link #unapply}).
 *
 * <p>Posts under {@code sourceDocType = "RECEIPT"}, not {@code "PAYMENT"} — plan 14's own choice, to
 * stay unambiguous from {@code purchasing.SupplierPayment}'s identical-shaped posting inside the one
 * shared {@code journal_entry} table.
 */
@Service
@Transactional(readOnly = true)
public class CustomerReceiptService {

    private static final String SOURCE_DOC_TYPE = SourceDocType.RECEIPT;

    private final CustomerReceiptRepository receipts;
    private final SalesInvoiceRepository invoices;
    private final SalesValidation validation;
    private final SalesRequiredAccounts requiredAccounts;
    private final PostingService posting;
    private final LedgerQuery ledger;
    private final SettlementService settlement;
    private final SequenceService sequences;
    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final IdempotencyGuard idempotency;
    private final SalesMetrics metrics;
    private final SalesLabels labels;
    private final JdbcTemplate jdbc;
    private final SalesListPlaces places;

    CustomerReceiptService(CustomerReceiptRepository receipts, SalesInvoiceRepository invoices,
                          SalesValidation validation,
                          SalesRequiredAccounts requiredAccounts, PostingService posting,
                          LedgerQuery ledger, SettlementService settlement,
                          SequenceService sequences, AuthorizationService authorization,
                          AuditLog audit, IdempotencyGuard idempotency, SalesMetrics metrics,
                          SalesLabels labels, JdbcTemplate jdbc, SalesListPlaces places) {
        this.places = places;
        this.labels = labels;
        this.jdbc = jdbc;
        this.receipts = receipts;
        this.invoices = invoices;
        this.validation = validation;
        this.requiredAccounts = requiredAccounts;
        this.posting = posting;
        this.ledger = ledger;
        this.settlement = settlement;
        this.sequences = sequences;
        this.authorization = authorization;
        this.audit = audit;
        this.idempotency = idempotency;
        this.metrics = metrics;
    }

    // ---------------------------------------------------------------- commands

    @Transactional
    public IdempotentResult<CustomerReceiptResponse> record(String idempotencyKey,
                                                             RecordCustomerReceiptCommand command) {
        return idempotency.execute("sales.customerReceipt.record", scopedKey(idempotencyKey),
                command, 201, CustomerReceiptResponse.class, () -> doRecord(command));
    }

    /** Package-visible for {@code QuickSaleService} — called directly (not through the
     *  {@code IdempotencyGuard}-wrapped public {@link #record}) against the invoice just created
     *  moments earlier in the same transaction, when {@code amountPaidNow} is given. Grabs its own
     *  {@code RCT-} number. */
    CustomerReceiptResponse doRecord(RecordCustomerReceiptCommand command) {
        return doRecord(command, null);
    }

    /** As {@link #doRecord(RecordCustomerReceiptCommand)}, but takes an already-allocated
     *  {@code RCT-} number instead of grabbing its own when {@code preAllocatedReceiptNo} is
     *  non-null — see {@code SalesOrderService.doCreate}'s twin overload and {@code
     *  QuickSaleService.doSell}'s own javadoc for why. */
    CustomerReceiptResponse doRecord(RecordCustomerReceiptCommand command, String preAllocatedReceiptNo) {
        // The money is taken at a location — a shop's cashier collects at their own shop (core plan 23).
        authorization.require(SalesPermission.RECEIVE, ScopeRef.location(command.locationId()));
        LocationView where = validation.requireActiveLocation(command.locationId(), command.organizationId());
        validation.requireCustomerInOrg(command.customerId(), command.organizationId());
        requireAllocatable(command.organizationId(), command.customerId(), command.amount(), command.allocations());

        String receiptNo = preAllocatedReceiptNo != null ? preAllocatedReceiptNo
                : sequences.next(SequenceRef.of(command.organizationId(), "CUSTOMER_RECEIPT", "RCT-"));
        CustomerReceipt receipt = CustomerReceipt.record(command.organizationId(), command.locationId(),
                where.effectiveOrgUnitId(), command.customerId(), receiptNo, command.amount(), command.paymentMethod(),
                command.reference(), command.occurredAt(), command.memo(), authorization.current().id());
        receipt = receipts.saveAndFlush(receipt);

        postCustomerReceiptJournalEntry(receipt);
        settle(receipt, command.allocations());
        metrics.documentPosted("customer_receipt");
        return toResponses(List.of(receipt)).getFirst();
    }

    /**
     * Applies more of an existing receipt's money to invoices - the unallocated remainder of an advance, say (core plan 43,
     * X3c). {@code SALES.RECEIVE} at the receipt's place; a receipt the caller cannot read is a 404 like one that does not exist.
     */
    @Transactional
    public IdempotentResult<CustomerReceiptResponse> apply(String idempotencyKey, ApplyReceiptCommand command) {
        return idempotency.execute("sales.customerReceipt.apply", scopedKey(idempotencyKey),
                command, 201, CustomerReceiptResponse.class, () -> doApply(command));
    }

    private CustomerReceiptResponse doApply(ApplyReceiptCommand command) {
        CustomerReceipt receipt = requireReceivable(command.receiptId());
        BigDecimal unallocated = receipt.getAmount().subtract(allocatedOf(receipt.getId()));
        requireAllocatable(receipt.getOrganizationId(), receipt.getCustomerId(), unallocated, command.allocations());
        settle(receipt, command.allocations());
        return toResponses(List.of(receipt)).getFirst();
    }

    /**
     * Takes one match of a receipt back, whole: the invoice owes that much again and the receipt has it to apply elsewhere. The
     * money does not move and nothing is posted (core plan 43, X3c). A match that is not in force on this receipt is a 404.
     */
    @Transactional
    public IdempotentResult<CustomerReceiptResponse> unapply(String idempotencyKey, UUID receiptId, UUID allocationId) {
        return idempotency.execute("sales.customerReceipt.unapply", scopedKey(idempotencyKey),
                Map.of("receiptId", receiptId.toString(), "allocationId", allocationId.toString()),
                201, CustomerReceiptResponse.class, () -> doUnapply(receiptId, allocationId));
    }

    private CustomerReceiptResponse doUnapply(UUID receiptId, UUID allocationId) {
        CustomerReceipt receipt = requireReceivable(receiptId);
        boolean inForce = ledger.settlements(SOURCE_DOC_TYPE, List.of(receiptId)).getOrDefault(receiptId, List.of()).stream()
                .anyMatch(match -> match.allocationId().equals(allocationId));
        if (!inForce) {
            throw DomainException.notFound(RECEIPT_ALLOCATION_NOT_FOUND, "receipt allocation", allocationId);
        }
        settlement.unapply(receipt.getOrganizationId(), allocationId, authorization.current().id());
        return toResponses(List.of(receipt)).getFirst();
    }

    /** What of the receipt is already matched to documents, from the matches in force. */
    private BigDecimal allocatedOf(UUID receiptId) {
        return ledger.settlements(SOURCE_DOC_TYPE, List.of(receiptId)).getOrDefault(receiptId, List.of()).stream()
                .map(SettledDocumentView::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /**
     * Checks a list of allocations before anything is written: they fit in what the receipt has to give, and every invoice named
     * is this organization's and this customer's - {@code PAID_DOCUMENT_NOT_FOUND} whichever of "no such invoice" and "someone
     * else's" is true (rule 16) - and not free. The one exception is this organization's and this customer's own zero-total
     * invoice, which posts no receivable: that is {@code PAID_DOCUMENT_NOT_PAYABLE}, since the caller can already see it exists.
     */
    private void requireAllocatable(UUID organizationId, UUID customerId, BigDecimal available,
                                    List<RecordCustomerReceiptCommand.Allocation> allocations) {
        BigDecimal total = allocations.stream().map(RecordCustomerReceiptCommand.Allocation::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (total.compareTo(available) > 0) {
            throw DomainException.conflict(RECEIPT_ALLOCATIONS_EXCEED_AMOUNT,
                    "the allocations add up to " + total.toPlainString() + ", more than the " + available.toPlainString()
                            + " this receipt has to apply");
        }
        Map<UUID, SalesInvoice> named = new HashMap<>();
        invoices.findAllById(allocations.stream().map(RecordCustomerReceiptCommand.Allocation::documentId).distinct().toList())
                .forEach(invoice -> named.put(invoice.getId(), invoice));
        for (RecordCustomerReceiptCommand.Allocation allocation : allocations) {
            SalesInvoice invoice = named.get(allocation.documentId());
            if (invoice == null || !invoice.getOrganizationId().equals(organizationId)
                    || !invoice.getCustomerId().equals(customerId)) {
                throw DomainException.notFound(PAID_DOCUMENT_NOT_FOUND, "paid document", allocation.documentId());
            }
            if (invoice.isFree()) {
                throw DomainException.conflict(PAID_DOCUMENT_NOT_PAYABLE,
                        "sales invoice " + invoice.getId() + " totals zero; there is nothing to pay",
                        Map.of("paidDocumentId", invoice.getId().toString()));
            }
        }
    }

    /** Matches the receipt's money to the named invoices, all or nothing, in the order given. */
    private void settle(CustomerReceipt receipt, List<RecordCustomerReceiptCommand.Allocation> allocations) {
        if (allocations.isEmpty()) {
            return;
        }
        settlement.settle(new SettlementCommand(receipt.getOrganizationId(), PartyType.CUSTOMER, receipt.getCustomerId(),
                new SettlementCommand.DocumentRef(SOURCE_DOC_TYPE, receipt.getId()),
                allocations.stream().map(a -> new SettlementCommand.Application(
                        new SettlementCommand.DocumentRef(a.documentType().name(), a.documentId()), a.amount())).toList()),
                authorization.current().id());
    }

    /** Readable (else the same 404 as a receipt that does not exist, rule 16), then receivable at its place (else 403). */
    private CustomerReceipt requireReceivable(UUID id) {
        CustomerReceipt receipt = requireReadable(id);
        authorization.require(SalesPermission.RECEIVE, ScopeRef.location(receipt.getLocationId()));
        return receipt;
    }

    // ---------------------------------------------------------------- queries

    public CustomerReceiptResponse getById(UUID id) {
        return toResponses(List.of(requireReadable(id))).getFirst();
    }

    /**
     * The organization's customer receipts, newest first by {@code (occurred_at, id)} (core plan
     * 18e), each naming the document it paid — one ledger read for the whole page. Out of scope
     * reads as an empty page (rule 16).
     */
    @Transactional(readOnly = true)
    public CursorPage<CustomerReceiptResponse> list(UUID organizationId, UUID locationId, UUID orgUnitId,
                                                    UUID customerId, Instant from, Instant to, String q, String cursor, int limit) {
        Optional<List<DocumentKeyset.Condition>> where = places.conditions(organizationId, locationId, orgUnitId)
                .map(c -> DocumentKeyset.and(c, DocumentKeyset.containing(q, "receipt_no")));
        if (where.isEmpty()) {
            return CursorPage.empty();
        }
        int size = Cursor.limit(limit);
        List<DocumentKeyset.Row> rows = DocumentKeyset.page(jdbc, "sales.customer_receipt", organizationId,
                SalesOrderService.withPlaces(where.get(), DocumentKeyset.filters("customer_id", customerId)),
                from, to, DocumentKeyset.after(cursor, LIST_TAG), size);
        List<DocumentKeyset.Row> kept = rows.size() > size ? rows.subList(0, size) : rows;
        Map<UUID, CustomerReceipt> byId = new HashMap<>();
        receipts.findAllById(kept.stream().map(DocumentKeyset.Row::id).toList())
                .forEach(r -> byId.put(r.getId(), r));
        List<CustomerReceiptResponse> items = toResponses(kept.stream().map(r -> byId.get(r.id())).toList());
        return new CursorPage<>(items, rows.size() > size ? DocumentKeyset.next(LIST_TAG, kept.getLast()) : null);
    }

    private static final String LIST_TAG = "customer-receipts";

    private List<CustomerReceiptResponse> toResponses(List<CustomerReceipt> page) {
        Map<UUID, List<SettledDocumentView>> settled = ledger.settlements(SOURCE_DOC_TYPE,
                page.stream().map(CustomerReceipt::getId).toList());
        Map<UUID, String> invoiceNos = new HashMap<>();
        invoices.findAllById(settled.values().stream().flatMap(List::stream)
                        .filter(m -> SourceDocType.SALES_INVOICE.equals(m.sourceDocType())).map(SettledDocumentView::sourceDocId)
                        .distinct().toList())
                .forEach(invoice -> invoiceNos.put(invoice.getId(), invoice.getInvoiceNo()));
        SalesLabels.Request request = labels.request();
        page.forEach(receipt -> request.location(receipt.getLocationId()).customer(receipt.getCustomerId()));
        SalesLabels.Labels names = request.resolve();
        return page.stream().map(receipt -> {
            List<SettledDocumentView> matches = settled.getOrDefault(receipt.getId(), List.of());
            List<ReceiptAllocationResponse> allocations = matches.stream()
                    .map(m -> new ReceiptAllocationResponse(m.allocationId(), m.sourceDocType(), m.sourceDocId(),
                            invoiceNos.get(m.sourceDocId()), m.amount(), m.allocatedAt()))
                    .toList();
            BigDecimal unallocated = receipt.getAmount()
                    .subtract(matches.stream().map(SettledDocumentView::amount).reduce(BigDecimal.ZERO, BigDecimal::add));
            // The original shape of a receipt: the one document it paid. Null when it paid none or several.
            SettledDocumentView only = matches.size() == 1 ? matches.getFirst() : null;
            PaidDocumentType onlyType = only != null && SourceDocType.SALES_INVOICE.equals(only.sourceDocType())
                    ? PaidDocumentType.SALES_INVOICE : null;
            CustomerSummary customer = names.customer(receipt.getCustomerId());
            return new CustomerReceiptResponse(receipt.getId(), receipt.getOrganizationId(),
                    receipt.getLocationId(), names.location(receipt.getLocationId()).code(), receipt.getOrgUnitId(),
                    receipt.getCustomerId(),
                    customer.code(), customer.name(), receipt.getReceiptNo(), receipt.getAmount(),
                    receipt.getPaymentMethod(), receipt.getReference(), receipt.getOccurredAt(),
                    receipt.getMemo(), receipt.getCreatedAt(), receipt.getCreatedBy(),
                    onlyType, onlyType != null ? only.sourceDocId() : null, allocations, unallocated);
        }).toList();
    }

    // ---------------------------------------------------------------- helpers

    /** Dr Cash-or-Bank / Cr AR_CONTROL[customer] — the mirror image of
     *  {@code postSupplierPaymentJournalEntry}'s Dr AP / Cr Bank, AR being debit-normal. */
    private JournalEntryView postCustomerReceiptJournalEntry(CustomerReceipt receipt) {
        UUID arAccount = requiredAccounts.require(receipt.getOrganizationId(), AccountRole.AR_CONTROL);
        // Cash or bank - and which account of that role: a till per shop, a wallet per provider, if the organization's
        // posting rules say so; the pooled account otherwise.
        Determination settlement = requiredAccounts.settlement(receipt.getOrganizationId(), receipt.getPaymentMethod(),
                PostingContext.at(receipt.getLocationId()).withOrgUnit(receipt.getOrgUnitId()));

        List<JournalLineCommand> lines = List.of(
                new JournalLineCommand(settlement.accountId(), receipt.getAmount(), BigDecimal.ZERO,
                        null, null, null, null, "Receipt " + receipt.getReceiptNo()).chosenBy(settlement.ruleId()),
                new JournalLineCommand(arAccount, BigDecimal.ZERO, receipt.getAmount(),
                        receipt.getCustomerId(), null, null, null,
                        "Receipt " + receipt.getReceiptNo()));

        return posting.post(new JournalCommand(receipt.getOrganizationId(), receipt.getLocationId(), receipt.getOrgUnitId(),
                receipt.getOccurredAt(), SOURCE_DOC_TYPE, receipt.getId(),
                "Receipt " + receipt.getReceiptNo(), lines));
    }

    private CustomerReceipt requireReadable(UUID id) {
        CustomerReceipt receipt = receipts.findById(id)
                .orElseThrow(() -> DomainException.notFound(CUSTOMER_RECEIPT_NOT_FOUND, "customer receipt", id));
        if (!authorization.has(SalesPermission.READ, ScopeRef.location(receipt.getLocationId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", id,
                    Map.of("permission", SalesPermission.READ.code(),
                            "scopeType", "LOCATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(CUSTOMER_RECEIPT_NOT_FOUND, "customer receipt", id);
        }
        return receipt;
    }

    private String scopedKey(String idempotencyKey) {
        return authorization.current().id() + ":" + idempotencyKey;
    }
}
