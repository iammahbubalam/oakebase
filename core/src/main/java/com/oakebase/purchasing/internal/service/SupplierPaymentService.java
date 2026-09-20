package com.oakebase.purchasing.internal.service;

import com.oakebase.accounting.api.command.JournalCommand;
import com.oakebase.accounting.api.command.JournalLineCommand;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.sequence.SequenceRef;
import com.oakebase.platform.api.sequence.SequenceService;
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

import static com.oakebase.purchasing.internal.error.PurchasingError.SUPPLIER_PAYMENT_NOT_FOUND;

/**
 * The transaction boundary for {@link SupplierPayment} — the simplest document in this module: no
 * lines, no lock to take (nothing else can mutate a supplier's AP balance concurrently in a way
 * this write conflicts with, since {@code AP_CONTROL} is a control account summed over independent
 * append-only lines, not a row two payments could race on). One command, {@code Dr AP Control / Cr
 * Bank-or-Cash} (spec §9.6).
 */
@Service
@Transactional(readOnly = true)
public class SupplierPaymentService {

    private final SupplierPaymentRepository payments;
    private final PurchasingValidation validation;
    private final RequiredAccounts requiredAccounts;
    private final PostingService posting;
    private final SequenceService sequences;
    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final IdempotencyGuard idempotency;
    private final PurchasingMetrics metrics;

    SupplierPaymentService(SupplierPaymentRepository payments, PurchasingValidation validation,
                          RequiredAccounts requiredAccounts, PostingService posting,
                          SequenceService sequences, AuthorizationService authorization,
                          AuditLog audit, IdempotencyGuard idempotency, PurchasingMetrics metrics) {
        this.payments = payments;
        this.validation = validation;
        this.requiredAccounts = requiredAccounts;
        this.posting = posting;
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

        String paymentNo = sequences.next(SequenceRef.of(command.organizationId(), "SUPPLIER_PAYMENT", "PMT-"));
        SupplierPayment payment = SupplierPayment.record(command.organizationId(), command.branchId(),
                command.supplierId(), paymentNo, command.amount(), command.paymentMethod(),
                command.reference(), command.occurredAt(), command.memo(), authorization.current().id());
        payment = payments.saveAndFlush(payment);

        postSupplierPaymentJournalEntry(payment);
        metrics.documentPosted("supplier_payment");
        return toResponse(payment);
    }

    // ---------------------------------------------------------------- queries

    public SupplierPaymentResponse getById(UUID id) {
        return toResponse(requireReadable(id));
    }

    // ---------------------------------------------------------------- helpers

    private void postSupplierPaymentJournalEntry(SupplierPayment payment) {
        UUID apAccount = requiredAccounts.require(payment.getOrganizationId(), AccountRole.AP_CONTROL);
        UUID settlementAccount = requiredAccounts.requireSettlementAccount(payment.getOrganizationId(),
                payment.getPaymentMethod());

        List<JournalLineCommand> lines = List.of(
                new JournalLineCommand(apAccount, payment.getAmount(), BigDecimal.ZERO,
                        null, payment.getSupplierId(), null, null, null,
                        "Payment " + payment.getPaymentNo()),
                new JournalLineCommand(settlementAccount, BigDecimal.ZERO, payment.getAmount(),
                        null, null, null, null, null, "Payment " + payment.getPaymentNo()));

        posting.post(new JournalCommand(payment.getOrganizationId(), payment.getBranchId(),
                payment.getOccurredAt(), "PAYMENT", payment.getId(),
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

    private static SupplierPaymentResponse toResponse(SupplierPayment payment) {
        return new SupplierPaymentResponse(payment.getId(), payment.getOrganizationId(),
                payment.getBranchId(), payment.getSupplierId(), payment.getPaymentNo(),
                payment.getAmount(), payment.getPaymentMethod(), payment.getReference(),
                payment.getOccurredAt(), payment.getMemo(), payment.getCreatedAt());
    }
}
