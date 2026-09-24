package com.oakebase.sales.internal.domain;

import com.oakebase.shared.Money;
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
import java.math.RoundingMode;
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

    /** Empty, with {@link #enteredUnitPrice}, only on a DRAFT prepared from a delivery template —
     *  priced by {@link #price} before its order confirms (plan 16). */
    @Column(name = "unit_price")
    private BigDecimal unitPrice;

    /** The quote as placed, in {@link #uomId}: every amount this line bills comes from these two,
     *  rounded once (plan 15). {@link #unitPrice} is the money-scale base-unit view, for display. */
    @Column(name = "entered_quantity", nullable = false, updatable = false)
    private BigDecimal enteredQuantity;

    @Column(name = "entered_unit_price")
    private BigDecimal enteredUnitPrice;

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

    SalesOrderLine(SalesOrder salesOrder, int lineNo, SalesOrderLineSpec spec) {
        this.salesOrder = salesOrder;
        this.lineNo = (short) lineNo;
        this.productId = spec.productId();
        this.uomId = spec.uomId();
        this.orderedQuantity = Amounts.requirePositive(spec.orderedQuantity(), "orderedQuantity");
        this.enteredQuantity = Amounts.requirePositive(spec.enteredQuantity(), "enteredQuantity");
        if (spec.unitPrice() != null || spec.enteredUnitPrice() != null) {
            price(spec.unitPrice(), spec.enteredUnitPrice());
        }
    }

    /** Sets the price — both views together, never one without the other. Only its order decides
     *  when that is allowed ({@link SalesOrder#priceLine}: while DRAFT). */
    void price(BigDecimal unitPrice, BigDecimal enteredUnitPrice) {
        this.unitPrice = Amounts.requireNonNegative(unitPrice, "unitPrice");
        this.enteredUnitPrice = Amounts.requireNonNegative(enteredUnitPrice, "enteredUnitPrice");
    }

    public boolean isPriced() {
        return enteredUnitPrice != null;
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

    /** What the whole line is worth: the quote, rounded once — 3 DOZEN @ 100 is 300.0000. Only for a
     *  priced line; see {@link #isPriced}. */
    public BigDecimal lineTotal() {
        return quotedAmount(orderedQuantity);
    }

    /**
     * What billing {@code quantity} more base units costs, when {@code billedBefore} base units of
     * the same delivery line are already billed: the difference of two cumulative amounts, so any
     * split of a quantity adds up to exactly what billing it in one go would.
     */
    public BigDecimal amountFor(BigDecimal billedBefore, BigDecimal quantity) {
        return quotedAmount(billedBefore.add(quantity)).subtract(quotedAmount(billedBefore));
    }

    /** {@code baseQuantity} of this line's base units, priced from the quote and rounded once:
     *  {@code baseQuantity x enteredQuantity x enteredUnitPrice / orderedQuantity}. */
    public BigDecimal quotedAmount(BigDecimal baseQuantity) {
        if (!isPriced()) {
            throw new IllegalStateException("line " + lineNo + " has no price yet");
        }
        return quotedAmount(baseQuantity, orderedQuantity, enteredQuantity, enteredUnitPrice);
    }

    /** The same rule for callers holding the four numbers but not the entity (the credit check's
     *  projection query). */
    public static BigDecimal quotedAmount(BigDecimal baseQuantity, BigDecimal orderedQuantity,
                                          BigDecimal enteredQuantity, BigDecimal enteredUnitPrice) {
        return baseQuantity.multiply(enteredQuantity).multiply(enteredUnitPrice)
                .divide(orderedQuantity, Money.SCALE, RoundingMode.HALF_UP);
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

    public BigDecimal getEnteredQuantity() {
        return enteredQuantity;
    }

    public BigDecimal getEnteredUnitPrice() {
        return enteredUnitPrice;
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
