package com.oakebase.purchasing.internal.domain;

import com.oakebase.purchasing.api.type.PaymentMethod;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A payment to a supplier — append-only, no lines, no reference to any specific invoice (plan 12's
 * "Why": {@code accounting.payment_allocation}'s write side is deliberately deferred; AP exposure
 * is correct without it since {@code AP_CONTROL} is a control account summed across every line
 * tagged with the supplier, not a per-invoice ledger).
 */
@Entity
@Table(name = "supplier_payment", schema = "purchasing")
public class SupplierPayment {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "branch_id", nullable = false, updatable = false)
    private UUID branchId;

    @Column(name = "supplier_id", nullable = false, updatable = false)
    private UUID supplierId;

    @Column(name = "payment_no", nullable = false, length = 30, updatable = false)
    private String paymentNo;

    @Column(name = "amount", nullable = false, updatable = false)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, length = 20, updatable = false)
    private PaymentMethod paymentMethod;

    @Column(name = "reference", length = 100, updatable = false)
    private String reference;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "memo", length = 500, updatable = false)
    private String memo;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    protected SupplierPayment() {
    }

    private SupplierPayment(UUID organizationId, UUID branchId, UUID supplierId, String paymentNo,
                            BigDecimal amount, PaymentMethod paymentMethod, String reference,
                            Instant occurredAt, String memo, UUID createdBy) {
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.branchId = Objects.requireNonNull(branchId, "branchId");
        this.supplierId = Objects.requireNonNull(supplierId, "supplierId");
        this.paymentNo = Objects.requireNonNull(paymentNo, "paymentNo");
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        this.amount = amount;
        this.paymentMethod = Objects.requireNonNull(paymentMethod, "paymentMethod");
        this.reference = reference;
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        this.memo = memo;
        this.createdBy = createdBy;
    }

    public static SupplierPayment record(UUID organizationId, UUID branchId, UUID supplierId,
                                         String paymentNo, BigDecimal amount,
                                         PaymentMethod paymentMethod, String reference,
                                         Instant occurredAt, String memo, UUID createdBy) {
        return new SupplierPayment(organizationId, branchId, supplierId, paymentNo, amount,
                paymentMethod, reference, occurredAt, memo, createdBy);
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public String getPaymentNo() {
        return paymentNo;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public String getReference() {
        return reference;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public String getMemo() {
        return memo;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof SupplierPayment that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return SupplierPayment.class.hashCode();
    }
}
