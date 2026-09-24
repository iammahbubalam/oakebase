package com.oakebase.sales.internal.domain;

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
 * One line of a {@link SalesOrder} — mutable (unlike every line entity elsewhere in this codebase,
 * mirroring {@code purchasing.PurchaseOrderLine}'s own exact precedent), because
 * {@link #deliveredQuantity} genuinely changes as {@code Delivery}s post against it. {@code @Version},
 * not {@code AuditableEntity}: the table carries no {@code created_by}/{@code updated_by}, just
 * {@code created_at}/{@code updated_at}/{@code version}.
 *
 * <p>{@code orderedQuantity}/{@code deliveredQuantity} are both in the product's <strong>base</strong>
 * unit, always — {@code uomId} is the unit the order was placed in, kept for display only.
 */
@Entity
@Table(name = "sales_order_line", schema = "sales")
public class SalesOrderLine {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sales_order_id", nullable = false, updatable = false)
    private SalesOrder salesOrder;

    @Column(name = "line_no", nullable = false, updatable = false)
    private short lineNo;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "uom_id", nullable = false, updatable = false)
    private UUID uomId;

    @Column(name = "ordered_quantity", nullable = false, updatable = false)
    private BigDecimal orderedQuantity;

    @Column(name = "delivered_quantity", nullable = false)
    private BigDecimal deliveredQuantity = BigDecimal.ZERO;

    @Column(name = "unit_price", nullable = false, updatable = false)
    private BigDecimal unitPrice;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected SalesOrderLine() {
    }

    SalesOrderLine(SalesOrder salesOrder, int lineNo, UUID productId, UUID uomId,
                  BigDecimal orderedQuantity, BigDecimal unitPrice) {
        this.salesOrder = salesOrder;
        this.lineNo = (short) lineNo;
        this.productId = productId;
        this.uomId = uomId;
        this.orderedQuantity = Amounts.requirePositive(orderedQuantity, "orderedQuantity");
        this.unitPrice = Amounts.requireNonNegative(unitPrice, "unitPrice");
    }

    /** What's still deliverable on this line. */
    BigDecimal remaining() {
        return orderedQuantity.subtract(deliveredQuantity);
    }

    void applyDelivery(BigDecimal quantity) {
        deliveredQuantity = deliveredQuantity.add(Amounts.requirePositive(quantity, "delivered quantity"));
    }

    /** Gives back quantity from a {@code Delivery} reversal. Never goes below zero — the caller (a
     *  reversal mirrors a real prior delivery exactly) guarantees that structurally, and this
     *  refuses rather than silently storing a negative delivered quantity if that ever breaks. */
    void applyReversal(BigDecimal quantity) {
        BigDecimal after = deliveredQuantity.subtract(Amounts.requirePositive(quantity, "reversed quantity"));
        if (after.signum() < 0) {
            throw new IllegalStateException("line " + lineNo + " would give back " + quantity
                    + " but only " + deliveredQuantity + " was delivered");
        }
        deliveredQuantity = after;
    }

    boolean isFullyDelivered() {
        return deliveredQuantity.compareTo(orderedQuantity) == 0;
    }

    BigDecimal lineTotal() {
        return orderedQuantity.multiply(unitPrice);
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

    public BigDecimal getDeliveredQuantity() {
        return deliveredQuantity;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public long getVersion() {
        return version;
    }

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof SalesOrderLine that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return SalesOrderLine.class.hashCode();
    }
}
