package com.oakebase.purchasing.internal.domain;

import com.oakebase.purchasing.api.type.PaymentMethod;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The informal/cash flow (plan 12's "Why") — goods received and fully settled in the same act.
 * Append-only, no draft state, structurally separate from {@link PurchaseOrder}: there is no order
 * to receive against, and none should be invented to make one fit. Posts exactly one balanced
 * entry, {@code Dr Inventory / Cr Cash-or-Bank} — no {@code GRNI}, no {@code AP_CONTROL}, no VAT
 * line, ever (the target supplier population — unregistered individual farmers — is exactly the
 * case where no input VAT is claimable in the first place).
 */
@Entity
@Table(name = "direct_purchase", schema = "purchasing")
public class DirectPurchase {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "branch_id", nullable = false, updatable = false)
    private UUID branchId;

    @Column(name = "warehouse_id", nullable = false, updatable = false)
    private UUID warehouseId;

    @Column(name = "supplier_id", nullable = false, updatable = false)
    private UUID supplierId;

    @Column(name = "reference_no", nullable = false, length = 30, updatable = false)
    private String referenceNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, length = 20, updatable = false)
    private PaymentMethod paymentMethod;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "memo", length = 500, updatable = false)
    private String memo;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @OneToMany(mappedBy = "directPurchase", cascade = CascadeType.ALL)
    @OrderBy("lineNo ASC")
    private List<DirectPurchaseLine> lines = new ArrayList<>();

    protected DirectPurchase() {
    }

    private DirectPurchase(UUID organizationId, UUID branchId, UUID warehouseId, UUID supplierId,
                           String referenceNo, PaymentMethod paymentMethod, Instant occurredAt,
                           String memo, UUID createdBy) {
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.branchId = Objects.requireNonNull(branchId, "branchId");
        this.warehouseId = Objects.requireNonNull(warehouseId, "warehouseId");
        this.supplierId = Objects.requireNonNull(supplierId, "supplierId");
        this.referenceNo = Objects.requireNonNull(referenceNo, "referenceNo");
        this.paymentMethod = Objects.requireNonNull(paymentMethod, "paymentMethod");
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        this.memo = memo;
        this.createdBy = createdBy;
    }

    public static DirectPurchase record(UUID organizationId, UUID branchId, UUID warehouseId,
                                        UUID supplierId, String referenceNo,
                                        PaymentMethod paymentMethod, Instant occurredAt, String memo,
                                        UUID createdBy, List<DirectPurchaseLineSpec> lineSpecs) {
        Objects.requireNonNull(lineSpecs, "lineSpecs");
        if (lineSpecs.isEmpty()) {
            throw new IllegalArgumentException("a direct purchase needs at least one line");
        }
        DirectPurchase purchase = new DirectPurchase(organizationId, branchId, warehouseId,
                supplierId, referenceNo, paymentMethod, occurredAt, memo, createdBy);
        int lineNo = 1;
        for (DirectPurchaseLineSpec spec : lineSpecs) {
            purchase.lines.add(new DirectPurchaseLine(purchase, lineNo++, spec.productId(),
                    spec.uomId(), spec.batchId(), spec.quantity(), spec.unitCost()));
        }
        return purchase;
    }

    public BigDecimal total() {
        return lines.stream().map(DirectPurchaseLine::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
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

    public UUID getWarehouseId() {
        return warehouseId;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public String getReferenceNo() {
        return referenceNo;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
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

    public List<DirectPurchaseLine> getLines() {
        return List.copyOf(lines);
    }

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof DirectPurchase that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return DirectPurchase.class.hashCode();
    }

    public record DirectPurchaseLineSpec(
            UUID productId, UUID uomId, UUID batchId, BigDecimal quantity, BigDecimal unitCost) {
    }
}
