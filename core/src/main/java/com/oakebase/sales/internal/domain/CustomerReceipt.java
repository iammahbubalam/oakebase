package com.oakebase.sales.internal.domain;

import com.oakebase.sales.api.type.PaymentMethod;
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
 * A payment received from a customer — append-only, no lines, no reference to any specific invoice (mirrors
 * {@code purchasing.SupplierPayment}: the link to what it settled is the matching in {@code accounting.allocation}, core
 * plan 43, X3; AR exposure is correct without it here too since {@code AR_CONTROL} is a control account summed across
 * every line tagged with the customer, not a per-invoice ledger).
 */
@Entity
@Table(name = "customer_receipt", schema = "sales")
public class CustomerReceipt {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "location_id", nullable = false, updatable = false)
    private UUID locationId;

    /**
     * The org unit that answered for the location when this document was recorded - stamped, never looked up
     * later (core plan 25, rule 19), so a reorganization changes only documents recorded afterwards.
     */
    @Column(name = "org_unit_id", updatable = false)
    private UUID orgUnitId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "receipt_no", nullable = false, length = 30, updatable = false)
    private String receiptNo;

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

    protected CustomerReceipt() {
    }

    private CustomerReceipt(UUID organizationId, UUID locationId, UUID orgUnitId, UUID customerId, String receiptNo,
                            BigDecimal amount, PaymentMethod paymentMethod, String reference,
                            Instant occurredAt, String memo, UUID createdBy) {
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.locationId = Objects.requireNonNull(locationId, "locationId");
        this.orgUnitId = orgUnitId;
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        this.receiptNo = Objects.requireNonNull(receiptNo, "receiptNo");
        this.amount = Amounts.requirePositive(amount, "amount");
        this.paymentMethod = Objects.requireNonNull(paymentMethod, "paymentMethod");
        this.reference = reference;
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        this.memo = memo;
        this.createdBy = createdBy;
    }

    public static CustomerReceipt record(UUID organizationId, UUID locationId, UUID orgUnitId, UUID customerId,
                                         String receiptNo, BigDecimal amount,
                                         PaymentMethod paymentMethod, String reference,
                                         Instant occurredAt, String memo, UUID createdBy) {
        return new CustomerReceipt(organizationId, locationId, orgUnitId, customerId, receiptNo, amount,
                paymentMethod, reference, occurredAt, memo, createdBy);
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public UUID getLocationId() {
        return locationId;
    }

    /** {@code null} when no org unit answered for the location at the time. */
    public UUID getOrgUnitId() {
        return orgUnitId;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public String getReceiptNo() {
        return receiptNo;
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
        return other instanceof CustomerReceipt that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return CustomerReceipt.class.hashCode();
    }
}
