package com.oakebase.purchasing.internal.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One line of a {@link PurchaseOrder} — mutable (unlike every line entity elsewhere in this
 * codebase), because {@link #receivedQuantity} genuinely changes as {@code GoodsReceipt}s post
 * against it. {@code @Version}, not {@code AuditableEntity}: the table carries no
 * {@code created_by}/{@code updated_by}, just {@code created_at}/{@code updated_at}/{@code version}.
 *
 * <p>{@code orderedQuantity}/{@code receivedQuantity} are both in the product's <strong>base</strong>
 * unit, always — {@code uomId} is the unit the order was placed in, kept for display only. See
 * {@link PurchaseOrder}'s class javadoc for why comparing them in the same unit matters.
 */
@Entity
@Table(name = "purchase_order_line", schema = "purchasing")
public class PurchaseOrderLine {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "purchase_order_id", nullable = false, updatable = false)
    private PurchaseOrder purchaseOrder;

    @Column(name = "line_no", nullable = false, updatable = false)
    private short lineNo;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "uom_id", nullable = false, updatable = false)
    private UUID uomId;

    @Column(name = "ordered_quantity", nullable = false, updatable = false)
    private BigDecimal orderedQuantity;

    @Column(name = "received_quantity", nullable = false)
    private BigDecimal receivedQuantity = BigDecimal.ZERO;

    @Column(name = "unit_cost", nullable = false, updatable = false)
    private BigDecimal unitCost;

    @Column(name = "tax_code_id", updatable = false)
    private UUID taxCodeId;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected PurchaseOrderLine() {
    }

    PurchaseOrderLine(PurchaseOrder purchaseOrder, int lineNo, UUID productId, UUID uomId,
                      BigDecimal orderedQuantity, BigDecimal unitCost, UUID taxCodeId) {
        this.purchaseOrder = purchaseOrder;
        this.lineNo = (short) lineNo;
        this.productId = productId;
        this.uomId = uomId;
        this.orderedQuantity = orderedQuantity;
        this.unitCost = unitCost;
        this.taxCodeId = taxCodeId;
    }

    /** What's still receivable on this line. */
    BigDecimal remaining() {
        return orderedQuantity.subtract(receivedQuantity);
    }

    void applyReceipt(BigDecimal quantity) {
        receivedQuantity = receivedQuantity.add(quantity);
    }

    /** Gives back quantity from a {@code GoodsReceipt} reversal. Never goes below zero — the
     *  caller (a reversal mirrors a real prior receipt exactly) guarantees that structurally. */
    void applyReversal(BigDecimal quantity) {
        receivedQuantity = receivedQuantity.subtract(quantity);
    }

    boolean isFullyReceived() {
        return receivedQuantity.compareTo(orderedQuantity) == 0;
    }

    boolean isPartiallyReceived() {
        return receivedQuantity.signum() > 0 && !isFullyReceived();
    }

    public UUID getId() {
        return id;
    }

    public short getLineNo() {
        return lineNo;
    }

    public UUID getProductId() {
        return productId;
    }

    public UUID getUomId() {
        return uomId;
    }

    public BigDecimal getOrderedQuantity() {
        return orderedQuantity;
    }

    public BigDecimal getReceivedQuantity() {
        return receivedQuantity;
    }

    public BigDecimal getUnitCost() {
        return unitCost;
    }

    public UUID getTaxCodeId() {
        return taxCodeId;
    }

    public long getVersion() {
        return version;
    }

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof PurchaseOrderLine that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return PurchaseOrderLine.class.hashCode();
    }
}
