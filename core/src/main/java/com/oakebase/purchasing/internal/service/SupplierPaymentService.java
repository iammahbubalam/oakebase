package com.oakebase.purchasing.internal.service;

import com.oakebase.accounting.api.command.JournalCommand;
import com.oakebase.accounting.api.command.JournalLineCommand;
import com.oakebase.accounting.api.command.PaymentAllocationService;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.SourceDocType;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.accounting.api.view.JournalLineView;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.sequence.SequenceRef;
import com.oakebase.platform.api.sequence.SequenceService;
import com.oakebase.purchasing.api.type.PaidDocumentType;
import com.oakebase.purchasing.internal.domain.SupplierPayment;
import com.oakebase.purchasing.internal.permission.PurchasingPermission;
import com.oakebase.purchasing.internal.persistence.SupplierPaymentRepository;
import com.oakebase.purchasing.internal.service.command.RecordSupplierPaymentCommand;
import com.oakebase.purchasing.internal.web.response.SupplierPaymentResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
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

    SupplierPaymentService(SupplierPaymentRepository payments, PurchasingValidation validation,
                          RequiredAccounts requiredAccounts, PostingService posting,
                          LedgerQuery ledger, PaymentAllocationService allocations,
                          SequenceService sequences, AuthorizationService authorization,
                          AuditLog audit, IdempotencyGuard idempotency, PurchasingMetrics metrics) {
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
        validation.requireActiveBranchInOrg(command.branchId(), command.organizationId());
        validation.requireActiveSupplierInOrg(command.supplierId(), command.organizationId());
        UUID invoiceEntryId = resolvePaidDocument(command);

        String paymentNo = sequences.next(SequenceRef.of(command.organizationId(), "SUPPLIER_PAYMENT", "PMT-"));
        SupplierPayment payment = SupplierPayment.record(command.organizationId(), command.branchId(),
                command.supplierId(), paymentNo, command.amount(), command.paymentMethod(),
                command.reference(), command.occurredAt(), command.memo(), authorization.current().id());
        payment = payments.saveAndFlush(payment);

        JournalEntryView paymentEntry = postSupplierPaymentJournalEntry(payment);
        allocations.allocate(paymentEntry.id(), invoiceEntryId, null, command.supplierId(),
                payment.getAmount(), authorization.current().id());
        metrics.documentPosted("supplier_payment");
        return toResponse(payment, command.paidDocumentType(), command.paidDocumentId());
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
        SupplierPayment payment = requireReadable(id);
        JournalEntryView paymentEntry = ledger.entriesForDocument(SourceDocType.PAYMENT, payment.getId())
                .stream().findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "supplier payment " + id + " was never posted to the ledger"));
        JournalEntryView invoiceEntry = ledger.entryForPayment(paymentEntry.id())
                .orElseThrow(() -> new IllegalStateException(
                        "supplier payment " + id + " has no allocation recorded against it"));
        return toResponse(payment, PaidDocumentType.valueOf(invoiceEntry.sourceDocType()),
                invoiceEntry.sourceDocId());
    }

    // ---------------------------------------------------------------- helpers

    private JournalEntryView postSupplierPaymentJournalEntry(SupplierPayment payment) {
        UUID apAccount = requiredAccounts.require(payment.getOrganizationId(), AccountRole.AP_CONTROL);
        UUID settlementAccount = requiredAccounts.requireSettlementAccount(payment.getOrganizationId(),
                payment.getPaymentMethod());

        List<JournalLineCommand> lines = List.of(
                new JournalLineCommand(apAccount, payment.getAmount(), BigDecimal.ZERO,
                        null, payment.getSupplierId(), null, null, null,
                        "Payment " + payment.getPaymentNo()),
                new JournalLineCommand(settlementAccount, BigDecimal.ZERO, payment.getAmount(),
                        null, null, null, null, null, "Payment " + payment.getPaymentNo()));

        return posting.post(new JournalCommand(payment.getOrganizationId(), payment.getBranchId(),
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

    private static SupplierPaymentResponse toResponse(SupplierPayment payment,
                                                       PaidDocumentType paidDocumentType,
                                                       UUID paidDocumentId) {
        return new SupplierPaymentResponse(payment.getId(), payment.getOrganizationId(),
                payment.getBranchId(), payment.getSupplierId(), payment.getPaymentNo(),
                payment.getAmount(), payment.getPaymentMethod(), payment.getReference(),
                payment.getOccurredAt(), payment.getMemo(), payment.getCreatedAt(),
                paidDocumentType, paidDocumentId);
    }
}
