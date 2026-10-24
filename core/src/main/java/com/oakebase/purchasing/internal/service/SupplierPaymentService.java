package com.oakebase.purchasing.internal.service;

import com.oakebase.accounting.api.command.JournalCommand;
import com.oakebase.accounting.api.command.JournalLineCommand;
import com.oakebase.accounting.api.command.SettlementCommand;
import com.oakebase.accounting.api.command.SettlementService;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.PartyType;
import com.oakebase.accounting.api.type.SourceDocType;
import com.oakebase.accounting.api.view.Determination;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.accounting.api.view.JournalLineView;
import com.oakebase.accounting.api.view.SettledDocumentView;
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
import com.oakebase.purchasing.api.type.PaidDocumentType;
import com.oakebase.purchasing.internal.domain.SupplierPayment;
import com.oakebase.purchasing.internal.permission.PurchasingPermission;
import com.oakebase.purchasing.internal.persistence.SupplierPaymentRepository;
import com.oakebase.purchasing.internal.service.command.ApplyPaymentCommand;
import com.oakebase.purchasing.internal.service.command.RecordSupplierPaymentCommand;
import com.oakebase.purchasing.internal.web.response.PaymentAllocationResponse;
import com.oakebase.purchasing.internal.web.response.SupplierPaymentResponse;
import com.oakebase.supplier.api.view.SupplierSummary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.oakebase.purchasing.internal.error.PurchasingError.PAID_DOCUMENT_NOT_FOUND;
import static com.oakebase.purchasing.internal.error.PurchasingError.PAYMENT_ALLOCATIONS_EXCEED_AMOUNT;
import static com.oakebase.purchasing.internal.error.PurchasingError.PAYMENT_ALLOCATION_NOT_FOUND;
import static com.oakebase.purchasing.internal.error.PurchasingError.SUPPLIER_PAYMENT_NOT_FOUND;

/**
 * The transaction boundary for {@link SupplierPayment} — no lines, no lock on the payment's own
 * write (nothing else can mutate a supplier's AP balance concurrently in a way this write conflicts
 * with, since {@code AP_CONTROL} is a control account summed over independent append-only lines,
 * not a row two payments could race on). One command, two steps in the one transaction (plan 13,
 * rule 6): {@code Dr AP Control / Cr Bank-or-Cash} for the whole amount (spec §9.6), then match that money to the bills the
 * caller named, if any ({@link SettlementService#settle}, which takes the locks that need taking - on the bills' entries and
 * lines, not on this payment). A payment that names none is an advance: all of it a debit on the supplier's account until it
 * is applied ({@link #apply}) - and any match can be taken back ({@link #unapply}).
 */
@Service
@Transactional(readOnly = true)
public class SupplierPaymentService {

    private final SupplierPaymentRepository payments;
    private final PurchasingValidation validation;
    private final RequiredAccounts requiredAccounts;
    private final PostingService posting;
    private final LedgerQuery ledger;
    private final SettlementService settlement;
    private final SequenceService sequences;
    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final IdempotencyGuard idempotency;
    private final PurchasingMetrics metrics;
    private final PurchasingLabels labels;
    private final JdbcTemplate jdbc;

    SupplierPaymentService(SupplierPaymentRepository payments, PurchasingValidation validation,
                          RequiredAccounts requiredAccounts, PostingService posting,
                          LedgerQuery ledger, SettlementService settlement,
                          SequenceService sequences, AuthorizationService authorization,
                          AuditLog audit, IdempotencyGuard idempotency, PurchasingMetrics metrics,
                       PurchasingLabels labels, JdbcTemplate jdbc) {
        this.labels = labels;
        this.jdbc = jdbc;
        this.payments = payments;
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
    public IdempotentResult<SupplierPaymentResponse> record(String idempotencyKey,
                                                            RecordSupplierPaymentCommand command) {
        return idempotency.execute("purchasing.supplierPayment.record", scopedKey(idempotencyKey),
                command, 201, SupplierPaymentResponse.class, () -> doRecord(command));
    }

    private SupplierPaymentResponse doRecord(RecordSupplierPaymentCommand command) {
        authorization.require(PurchasingPermission.PAY, ScopeRef.organization(command.organizationId()));
        validation.requireActiveSupplierInOrg(command.supplierId(), command.organizationId());
        requireAllocatable(command.organizationId(), command.supplierId(), command.amount(), command.allocations());

        String paymentNo = sequences.next(SequenceRef.of(command.organizationId(), "SUPPLIER_PAYMENT", "PMT-"));
        SupplierPayment payment = SupplierPayment.record(command.organizationId(),
                command.supplierId(), paymentNo, command.amount(), command.paymentMethod(),
                command.reference(), command.occurredAt(), command.memo(), authorization.current().id());
        payment = payments.saveAndFlush(payment);

        postSupplierPaymentJournalEntry(payment);
        settle(payment, command.allocations());
        metrics.documentPosted("supplier_payment");
        return toResponses(List.of(payment)).getFirst();
    }

    /**
     * Applies more of an existing payment's money to bills - the unallocated remainder of an advance, say (core plan 43, X3d).
     * {@code PURCHASING.PAY} at the organization; a payment the caller cannot read is a 404 like one that does not exist.
     */
    @Transactional
    public IdempotentResult<SupplierPaymentResponse> apply(String idempotencyKey, ApplyPaymentCommand command) {
        return idempotency.execute("purchasing.supplierPayment.apply", scopedKey(idempotencyKey),
                command, 201, SupplierPaymentResponse.class, () -> doApply(command));
    }

    private SupplierPaymentResponse doApply(ApplyPaymentCommand command) {
        SupplierPayment payment = requirePayable(command.paymentId());
        BigDecimal unallocated = payment.getAmount().subtract(allocatedOf(payment.getId()));
        requireAllocatable(payment.getOrganizationId(), payment.getSupplierId(), unallocated, command.allocations());
        settle(payment, command.allocations());
        return toResponses(List.of(payment)).getFirst();
    }

    /**
     * Takes one match of a payment back, whole: the bill is owed again and the payment has that money to apply elsewhere. The
     * money does not move and nothing is posted (core plan 43, X3d). A match that is not in force on this payment is a 404.
     */
    @Transactional
    public IdempotentResult<SupplierPaymentResponse> unapply(String idempotencyKey, UUID paymentId, UUID allocationId) {
        return idempotency.execute("purchasing.supplierPayment.unapply", scopedKey(idempotencyKey),
                Map.of("paymentId", paymentId.toString(), "allocationId", allocationId.toString()),
                201, SupplierPaymentResponse.class, () -> doUnapply(paymentId, allocationId));
    }

    private SupplierPaymentResponse doUnapply(UUID paymentId, UUID allocationId) {
        SupplierPayment payment = requirePayable(paymentId);
        boolean inForce = ledger.settlements(SourceDocType.PAYMENT, List.of(paymentId)).getOrDefault(paymentId, List.of()).stream()
                .anyMatch(match -> match.allocationId().equals(allocationId));
        if (!inForce) {
            throw DomainException.notFound(PAYMENT_ALLOCATION_NOT_FOUND, "payment allocation", allocationId);
        }
        settlement.unapply(payment.getOrganizationId(), allocationId, authorization.current().id());
        return toResponses(List.of(payment)).getFirst();
    }

    /** What of the payment is already matched to documents, from the matches in force. */
    private BigDecimal allocatedOf(UUID paymentId) {
        return ledger.settlements(SourceDocType.PAYMENT, List.of(paymentId)).getOrDefault(paymentId, List.of()).stream()
                .map(SettledDocumentView::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /**
     * Checks a list of allocations before anything is written: they fit in what the payment has to give, and every bill named is
     * a payable document of this organization's and this supplier's - {@code PAID_DOCUMENT_NOT_FOUND} whichever of "no such
     * document", "someone else's" and "not payable at all" is true (rule 16).
     */
    private void requireAllocatable(UUID organizationId, UUID supplierId, BigDecimal available,
                                    List<RecordSupplierPaymentCommand.Allocation> allocations) {
        BigDecimal total = allocations.stream().map(RecordSupplierPaymentCommand.Allocation::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (total.compareTo(available) > 0) {
            throw DomainException.conflict(PAYMENT_ALLOCATIONS_EXCEED_AMOUNT,
                    "the allocations add up to " + total.toPlainString() + ", more than the " + available.toPlainString()
                            + " this payment has to apply");
        }
        for (RecordSupplierPaymentCommand.Allocation allocation : allocations) {
            requirePayableDocument(organizationId, supplierId, allocation);
        }
    }

    /** The document has an entry with a credit line on this organization's payable control account naming this supplier. */
    private void requirePayableDocument(UUID organizationId, UUID supplierId, RecordSupplierPaymentCommand.Allocation allocation) {
        UUID apAccount = requiredAccounts.require(organizationId, AccountRole.AP_CONTROL);
        for (JournalEntryView entry : ledger.entriesForDocument(allocation.documentType().name(), allocation.documentId())) {
            for (JournalLineView line : entry.lines()) {
                if (apAccount.equals(line.accountId()) && supplierId.equals(line.supplierId()) && line.credit().signum() > 0) {
                    return;
                }
            }
        }
        throw DomainException.notFound(PAID_DOCUMENT_NOT_FOUND, "paid document", allocation.documentId());
    }

    /** Matches the payment's money to the named bills, all or nothing, in the order given. */
    private void settle(SupplierPayment payment, List<RecordSupplierPaymentCommand.Allocation> allocations) {
        if (allocations.isEmpty()) {
            return;
        }
        settlement.settle(new SettlementCommand(payment.getOrganizationId(), PartyType.SUPPLIER, payment.getSupplierId(),
                new SettlementCommand.DocumentRef(SourceDocType.PAYMENT, payment.getId()),
                allocations.stream().map(a -> new SettlementCommand.Application(
                        new SettlementCommand.DocumentRef(a.documentType().name(), a.documentId()), a.amount())).toList()),
                authorization.current().id());
    }

    /** Readable (else the same 404 as a payment that does not exist, rule 16), then payable by the caller (else 403). */
    private SupplierPayment requirePayable(UUID id) {
        SupplierPayment payment = requireReadable(id);
        authorization.require(PurchasingPermission.PAY, ScopeRef.organization(payment.getOrganizationId()));
        return payment;
    }

    // ---------------------------------------------------------------- queries

    public SupplierPaymentResponse getById(UUID id) {
        return toResponses(List.of(requireReadable(id))).getFirst();
    }

    /**
     * The organization's supplier payments, each naming the document it paid (one ledger read per page), newest first by {@code (occurred_at, id)} (core plan 18e). Out of
     * scope reads as an empty page, indistinguishable from "none yet" (rule 16); {@code from}/{@code to}
     * inclusive.
     */
    @Transactional(readOnly = true)
    public CursorPage<SupplierPaymentResponse> list(UUID organizationId, UUID supplierId, Instant from, Instant to,
                                   String q, String cursor, int limit) {
        if (!authorization.has(PurchasingPermission.READ, ScopeRef.organization(organizationId))) {
            return CursorPage.empty();
        }
        int size = Cursor.limit(limit);
        List<DocumentKeyset.Row> rows = DocumentKeyset.page(jdbc, "purchasing.supplier_payment", organizationId,
                DocumentKeyset.and(DocumentKeyset.filters("supplier_id", supplierId), DocumentKeyset.containing(q, "payment_no")), from, to, DocumentKeyset.after(cursor, LIST_TAG), size);
        List<DocumentKeyset.Row> kept = rows.size() > size ? rows.subList(0, size) : rows;
        Map<UUID, SupplierPayment> byId = new HashMap<>();
        payments.findAllById(kept.stream().map(DocumentKeyset.Row::id).toList()).forEach(d -> byId.put(d.getId(), d));
        List<SupplierPaymentResponse> items = toResponses(kept.stream().map(r -> byId.get(r.id())).toList());
        return new CursorPage<>(items, rows.size() > size ? DocumentKeyset.next(LIST_TAG, kept.getLast()) : null);
    }

    private static final String LIST_TAG = "supplier-payments";

    private List<SupplierPaymentResponse> toResponses(List<SupplierPayment> page) {
        Map<UUID, List<SettledDocumentView>> settled = ledger.settlements(SourceDocType.PAYMENT,
                page.stream().map(SupplierPayment::getId).toList());
        Map<UUID, String> numbers = documentNumbers(settled.values().stream().flatMap(List::stream)
                .map(SettledDocumentView::sourceDocId).distinct().toList());
        PurchasingLabels.Request request = labels.request();
        page.forEach(payment -> request.supplier(payment.getSupplierId()));
        PurchasingLabels.Labels names = request.resolve();
        return page.stream().map(payment -> {
            List<SettledDocumentView> matches = settled.getOrDefault(payment.getId(), List.of());
            List<PaymentAllocationResponse> allocations = matches.stream()
                    .map(m -> new PaymentAllocationResponse(m.allocationId(), m.sourceDocType(), m.sourceDocId(),
                            numbers.get(m.sourceDocId()), m.amount(), m.allocatedAt()))
                    .toList();
            BigDecimal unallocated = payment.getAmount()
                    .subtract(matches.stream().map(SettledDocumentView::amount).reduce(BigDecimal.ZERO, BigDecimal::add));
            // The original shape of a payment: the one document it paid. Null when it paid none or several.
            SettledDocumentView only = matches.size() == 1 ? matches.getFirst() : null;
            PaidDocumentType onlyType = only == null ? null : paidDocumentType(only.sourceDocType());
            SupplierSummary supplier = names.supplier(payment.getSupplierId());
            return new SupplierPaymentResponse(payment.getId(), payment.getOrganizationId(),
                    payment.getSupplierId(),
                    supplier.code(), supplier.name(), payment.getPaymentNo(), payment.getAmount(),
                    payment.getPaymentMethod(), payment.getReference(), payment.getOccurredAt(), payment.getMemo(),
                    payment.getCreatedAt(), payment.getCreatedBy(), onlyType, onlyType != null ? only.sourceDocId() : null,
                    allocations, unallocated);
        }).toList();
    }

    private static PaidDocumentType paidDocumentType(String sourceDocType) {
        return SourceDocType.SUPPLIER_INVOICE.equals(sourceDocType) ? PaidDocumentType.SUPPLIER_INVOICE
                : SourceDocType.DIRECT_PURCHASE.equals(sourceDocType) ? PaidDocumentType.DIRECT_PURCHASE : null;
    }

    /**
     * The numbers of the bills a page of payments settled - one statement however many rows or kinds of bill, so the page costs
     * the same whatever it holds (the list tests measure this).
     */
    private Map<UUID, String> documentNumbers(List<UUID> billIds) {
        Map<UUID, String> numbers = new HashMap<>();
        jdbc.query("""
                SELECT d.id, d.no FROM (
                    SELECT id, invoice_no AS no FROM purchasing.supplier_invoice
                    UNION ALL
                    SELECT id, reference_no FROM purchasing.direct_purchase) d
                WHERE d.id = ANY (?)
                """, rs -> {
            numbers.put(rs.getObject("id", UUID.class), rs.getString("no"));
        }, (Object) billIds.toArray(UUID[]::new));
        return numbers;
    }

    // ---------------------------------------------------------------- helpers

    private JournalEntryView postSupplierPaymentJournalEntry(SupplierPayment payment) {
        UUID apAccount = requiredAccounts.require(payment.getOrganizationId(), AccountRole.AP_CONTROL);
        // Cash or bank - and which account of that role: a wallet per provider, if the organization's posting rules say so;
        // the pooled account otherwise.
        Determination settlement = requiredAccounts.settlement(payment.getOrganizationId(), payment.getPaymentMethod());

        List<JournalLineCommand> lines = List.of(
                new JournalLineCommand(apAccount, payment.getAmount(), BigDecimal.ZERO,
                        null, payment.getSupplierId(), null, null,
                        "Payment " + payment.getPaymentNo()),
                new JournalLineCommand(settlement.accountId(), BigDecimal.ZERO, payment.getAmount(),
                        null, null, null, null, "Payment " + payment.getPaymentNo()).chosenBy(settlement.ruleId()));

        return posting.post(new JournalCommand(payment.getOrganizationId(), null, null,
                payment.getOccurredAt(), SourceDocType.PAYMENT, payment.getId(),
                "Payment " + payment.getPaymentNo(), lines));
    }

    private SupplierPayment requireReadable(UUID id) {
        SupplierPayment payment = payments.findById(id)
                .orElseThrow(() -> DomainException.notFound(SUPPLIER_PAYMENT_NOT_FOUND, "supplier payment", id));
        if (!authorization.has(PurchasingPermission.READ, ScopeRef.organization(payment.getOrganizationId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", id,
                    Map.of("permission", PurchasingPermission.READ.code(),
                            "scopeType", "ORGANIZATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(SUPPLIER_PAYMENT_NOT_FOUND, "supplier payment", id);
        }
        return payment;
    }

    private String scopedKey(String idempotencyKey) {
        return authorization.current().id() + ":" + idempotencyKey;
    }
}
