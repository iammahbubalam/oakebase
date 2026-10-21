package com.oakebase.purchasing.internal.service;

import com.oakebase.accounting.api.command.JournalCommand;
import com.oakebase.accounting.api.command.JournalLineCommand;
import com.oakebase.accounting.api.command.PaymentAllocationService;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.SourceDocType;
import com.oakebase.accounting.api.view.Determination;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.accounting.api.view.JournalLineView;
import com.oakebase.accounting.api.view.PaidDocumentView;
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
import com.oakebase.purchasing.internal.service.command.RecordSupplierPaymentCommand;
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
import static com.oakebase.purchasing.internal.error.PurchasingError.SUPPLIER_PAYMENT_NOT_FOUND;

/**
 * The transaction boundary for {@link SupplierPayment} — no lines, no lock on the payment's own
 * write (nothing else can mutate a supplier's AP balance concurrently in a way this write conflicts
 * with, since {@code AP_CONTROL} is a control account summed over independent append-only lines,
 * not a row two payments could race on). One command, three steps in the one transaction (plan 13,
 * rule 6): {@code Dr AP Control / Cr Bank-or-Cash} (spec §9.6), then resolve the caller-named
 * {@code paidDocumentType}/{@code paidDocumentId} to its own journal entry, then
 * {@link PaymentAllocationService#allocate} — which takes the one lock that actually needs it, on
 * the invoice entry, not this payment.
 */
@Service
@Transactional(readOnly = true)
public class SupplierPaymentService {

    private final SupplierPaymentRepository payments;
    private final PurchasingValidation validation;
    private final RequiredAccounts requiredAccounts;
    private final PostingService posting;
    private final LedgerQuery ledger;
    private final PaymentAllocationService allocations;
    private final SequenceService sequences;
    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final IdempotencyGuard idempotency;
    private final PurchasingMetrics metrics;
    private final PurchasingLabels labels;
    private final JdbcTemplate jdbc;

    SupplierPaymentService(SupplierPaymentRepository payments, PurchasingValidation validation,
                          RequiredAccounts requiredAccounts, PostingService posting,
                          LedgerQuery ledger, PaymentAllocationService allocations,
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
        this.allocations = allocations;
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
        UUID invoiceEntryId = resolvePaidDocument(command);

        String paymentNo = sequences.next(SequenceRef.of(command.organizationId(), "SUPPLIER_PAYMENT", "PMT-"));
        SupplierPayment payment = SupplierPayment.record(command.organizationId(),
                command.supplierId(), paymentNo, command.amount(), command.paymentMethod(),
                command.reference(), command.occurredAt(), command.memo(), authorization.current().id());
        payment = payments.saveAndFlush(payment);

        JournalEntryView paymentEntry = postSupplierPaymentJournalEntry(payment);
        allocations.allocate(paymentEntry.id(), invoiceEntryId, null, command.supplierId(),
                payment.getAmount(), authorization.current().id());
        metrics.documentPosted("supplier_payment");
        return toResponses(List.of(payment), Map.of(payment.getId(),
                new PaidDocumentView(command.paidDocumentType().name(), command.paidDocumentId()))).getFirst();
    }

    /** Resolves {@code paidDocumentType}/{@code paidDocumentId} to the one journal entry it posted,
     *  and within it the single AP_CONTROL-crediting line tagged with this payment's own supplier —
     *  {@code PAID_DOCUMENT_NOT_FOUND} (rule 16) whichever of "doesn't exist"/"real but not this
     *  supplier's"/"real but not payable at all" is true, so none is distinguishable from another. */
    private UUID resolvePaidDocument(RecordSupplierPaymentCommand command) {
        UUID apAccount = requiredAccounts.require(command.organizationId(), AccountRole.AP_CONTROL);
        List<JournalEntryView> entries = ledger.entriesForDocument(
                command.paidDocumentType().name(), command.paidDocumentId());
        for (JournalEntryView entry : entries) {
            for (JournalLineView line : entry.lines()) {
                if (apAccount.equals(line.accountId()) && command.supplierId().equals(line.supplierId())
                        && line.credit().signum() > 0) {
                    return entry.id();
                }
            }
        }
        throw DomainException.notFound(PAID_DOCUMENT_NOT_FOUND, "paid document", command.paidDocumentId());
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

    /** Every payment writes its allocation in the same transaction as its posting (rule 6), so a
     *  payment the ledger cannot name a paid document for is a data-integrity fault. */
    private List<SupplierPaymentResponse> toResponses(List<SupplierPayment> page) {
        return toResponses(page, ledger.paidDocuments(SourceDocType.PAYMENT,
                page.stream().map(SupplierPayment::getId).toList()));
    }

    private List<SupplierPaymentResponse> toResponses(List<SupplierPayment> page, Map<UUID, PaidDocumentView> paid) {
        PurchasingLabels.Request request = labels.request();
        page.forEach(payment -> request.supplier(payment.getSupplierId()));
        PurchasingLabels.Labels names = request.resolve();
        return page.stream().map(payment -> {
            PaidDocumentView document = paid.get(payment.getId());
            if (document == null) {
                throw new IllegalStateException("supplier payment " + payment.getId()
                        + " has no allocation recorded against it");
            }
            SupplierSummary supplier = names.supplier(payment.getSupplierId());
            return new SupplierPaymentResponse(payment.getId(), payment.getOrganizationId(),
                    payment.getSupplierId(),
                    supplier.code(), supplier.name(), payment.getPaymentNo(), payment.getAmount(),
                    payment.getPaymentMethod(), payment.getReference(), payment.getOccurredAt(), payment.getMemo(),
                    payment.getCreatedAt(), payment.getCreatedBy(), PaidDocumentType.valueOf(document.sourceDocType()), document.sourceDocId());
        }).toList();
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
