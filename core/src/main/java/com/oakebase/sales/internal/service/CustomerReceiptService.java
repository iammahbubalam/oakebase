package com.oakebase.sales.internal.service;

import com.oakebase.accounting.api.command.JournalCommand;
import com.oakebase.accounting.api.command.JournalLineCommand;
import com.oakebase.accounting.api.command.PaymentAllocationService;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.PostingContext;
import com.oakebase.accounting.api.type.SourceDocType;
import com.oakebase.accounting.api.view.Determination;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.accounting.api.view.JournalLineView;
import com.oakebase.accounting.api.view.PaidDocumentView;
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
import com.oakebase.sales.internal.service.command.RecordCustomerReceiptCommand;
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

/**
 * The transaction boundary for {@link CustomerReceipt} — mirrors
 * {@code purchasing.SupplierPaymentService} exactly, AR's debit-normal side standing in for AP's
 * credit-normal one. No lines, no lock on the receipt's own write ({@code AR_CONTROL} is a control
 * account summed over independent append-only lines, not a row two receipts could race on). One
 * command, three steps in one transaction (rule 6): {@code Dr Cash-or-Bank / Cr AR_CONTROL}, then
 * resolve the caller-named {@code paidDocumentType}/{@code paidDocumentId} to its own journal entry,
 * then {@link PaymentAllocationService#allocate} — which takes the one lock that actually needs it,
 * on the invoice entry, not this receipt.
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
    private final PaymentAllocationService allocations;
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
                          LedgerQuery ledger, PaymentAllocationService allocations,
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
        this.allocations = allocations;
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
        UUID invoiceEntryId = resolvePaidDocument(command);

        String receiptNo = preAllocatedReceiptNo != null ? preAllocatedReceiptNo
                : sequences.next(SequenceRef.of(command.organizationId(), "CUSTOMER_RECEIPT", "RCT-"));
        CustomerReceipt receipt = CustomerReceipt.record(command.organizationId(), command.locationId(),
                where.effectiveOrgUnitId(), command.customerId(), receiptNo, command.amount(), command.paymentMethod(),
                command.reference(), command.occurredAt(), command.memo(), authorization.current().id());
        receipt = receipts.saveAndFlush(receipt);

        JournalEntryView receiptEntry = postCustomerReceiptJournalEntry(receipt);
        allocations.allocate(receiptEntry.id(), invoiceEntryId, command.customerId(), null,
                receipt.getAmount(), authorization.current().id());
        metrics.documentPosted("customer_receipt");
        return toResponses(List.of(receipt), Map.of(receipt.getId(),
                new PaidDocumentView(command.paidDocumentType().name(), command.paidDocumentId()))).getFirst();
    }

    /** Resolves {@code paidDocumentType}/{@code paidDocumentId} to the one journal entry it posted,
     *  and within it the single AR_CONTROL-debiting line tagged with this receipt's own customer —
     *  {@code PAID_DOCUMENT_NOT_FOUND} (rule 16) whichever of "doesn't exist"/"real but not this
     *  customer's" is true, so neither is distinguishable from the other. The one exception is this
     *  organization's and this customer's own zero-total invoice, which posts no AR entry: that is
     *  {@code PAID_DOCUMENT_NOT_PAYABLE} (409), since the caller can already see it exists. */
    private UUID resolvePaidDocument(RecordCustomerReceiptCommand command) {
        UUID arAccount = requiredAccounts.require(command.organizationId(), AccountRole.AR_CONTROL);
        List<JournalEntryView> entries = ledger.entriesForDocument(
                command.paidDocumentType().name(), command.paidDocumentId());
        for (JournalEntryView entry : entries) {
            for (JournalLineView line : entry.lines()) {
                if (arAccount.equals(line.accountId()) && command.customerId().equals(line.customerId())
                        && line.debit().signum() > 0) {
                    return entry.id();
                }
            }
        }
        if (isZeroTotalInvoiceOfThisCustomer(command)) {
            throw DomainException.conflict(PAID_DOCUMENT_NOT_PAYABLE,
                    "sales invoice " + command.paidDocumentId() + " totals zero; there is nothing to pay",
                    Map.of("paidDocumentId", command.paidDocumentId().toString()));
        }
        throw DomainException.notFound(PAID_DOCUMENT_NOT_FOUND, "paid document", command.paidDocumentId());
    }

    /** A free invoice posts no AR entry, so it can never be found above. Said plainly, rather than
     *  as "not found", once it is known to be this organization's and this customer's own —
     *  anything else still gets the rule-16 404 (module-auditor, seventh pass). */
    private boolean isZeroTotalInvoiceOfThisCustomer(RecordCustomerReceiptCommand command) {
        return command.paidDocumentType() == PaidDocumentType.SALES_INVOICE
                && invoices.findById(command.paidDocumentId())
                        .filter(invoice -> invoice.getOrganizationId().equals(command.organizationId())
                                && invoice.getCustomerId().equals(command.customerId()))
                        .map(SalesInvoice::isFree)
                        .orElse(false);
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

    /** Every receipt writes its allocation in the same transaction as its posting (rule 6), so a
     *  receipt the ledger cannot name a paid document for is a data-integrity fault. */
    private List<CustomerReceiptResponse> toResponses(List<CustomerReceipt> page) {
        Map<UUID, PaidDocumentView> paid = ledger.paidDocuments(SOURCE_DOC_TYPE,
                page.stream().map(CustomerReceipt::getId).toList());
        return toResponses(page, paid);
    }

    private List<CustomerReceiptResponse> toResponses(List<CustomerReceipt> page,
                                                      Map<UUID, PaidDocumentView> paid) {
        SalesLabels.Request request = labels.request();
        page.forEach(receipt -> request.location(receipt.getLocationId()).customer(receipt.getCustomerId()));
        SalesLabels.Labels names = request.resolve();
        return page.stream().map(receipt -> {
            PaidDocumentView document = paid.get(receipt.getId());
            if (document == null) {
                throw new IllegalStateException("customer receipt " + receipt.getId()
                        + " has no allocation recorded against it");
            }
            CustomerSummary customer = names.customer(receipt.getCustomerId());
            return new CustomerReceiptResponse(receipt.getId(), receipt.getOrganizationId(),
                    receipt.getLocationId(), names.location(receipt.getLocationId()).code(), receipt.getOrgUnitId(),
                    receipt.getCustomerId(),
                    customer.code(), customer.name(), receipt.getReceiptNo(), receipt.getAmount(),
                    receipt.getPaymentMethod(), receipt.getReference(), receipt.getOccurredAt(),
                    receipt.getMemo(), receipt.getCreatedAt(), receipt.getCreatedBy(),
                    PaidDocumentType.valueOf(document.sourceDocType()), document.sourceDocId());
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
