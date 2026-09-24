package com.oakebase.sales.internal.domain;

import com.oakebase.shared.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

/**
 * One line of a {@link Delivery}. Append-only, like its parent — built only by
 * {@link Delivery#addLine}. Always a positive quantity — see the migration's own comment on why
 * this doesn't need {@code goods_receipt_line}'s signed-for-reversal convention.
 *
 * <p>One {@code Delivery} line here does not necessarily correspond 1:1 with one line of the
 * caller's own delivery request — FEFO can split a single requested quantity across more than one
 * batch's reservation, producing more than one {@code DeliveryLine} (each its own batch/cost) for
 * what the caller sent as a single {@code salesOrderLineId}/quantity pair. {@code salesOrderId} is
 * denormalized from the parent {@code Delivery} — what makes the composite foreign keys possible,
 * the identical reasoning {@code GoodsReceiptLine}'s own javadoc gives.
 */
@Entity
@Table(name = "delivery_line", schema = "sales")
public class DeliveryLine {

    /** The nil-uuid sentinel for an untracked product — matches every other {@code batch_id}
     *  column in the codebase. */
    public static final UUID NIL_BATCH = UUID.fromString("00000000-0000-0000-0000-000000000000");

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "delivery_id", nullable = false, updatable = false)
    private Delivery delivery;

    @Column(name = "sales_order_id", nullable = false, updatable = false)
    private UUID salesOrderId;

    @Column(name = "sales_order_line_id", nullable = false, updatable = false)
    private UUID salesOrderLineId;

    @Column(name = "line_no", nullable = false, updatable = false)
    private short lineNo;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "uom_id", nullable = false, updatable = false)
    private UUID uomId;

    @Column(name = "batch_id", nullable = false, updatable = false)
    private UUID batchId = NIL_BATCH;

    @Column(name = "quantity", nullable = false, updatable = false)
    private BigDecimal quantity;

    @Column(name = "unit_cost", nullable = false, updatable = false)
    private BigDecimal unitCost;

    protected DeliveryLine() {
    }

    DeliveryLine(Delivery delivery, UUID salesOrderId, UUID salesOrderLineId, int lineNo,
                UUID productId, UUID uomId, UUID batchId, BigDecimal quantity, BigDecimal unitCost) {
        this.delivery = delivery;
        this.salesOrderId = salesOrderId;
        this.salesOrderLineId = salesOrderLineId;
        this.lineNo = (short) lineNo;
        this.productId = productId;
        this.uomId = uomId;
        this.batchId = batchId == null ? NIL_BATCH : batchId;
        this.quantity = Amounts.requirePositive(quantity, "quantity");
        this.unitCost = Amounts.requireNonNegative(unitCost, "unitCost");
    }

    public UUID getId() {
        return id;
    }

    public UUID getDeliveryId() {
        return delivery.getId();
    }

    public UUID getSalesOrderId() {
        return salesOrderId;
    }

    public UUID getSalesOrderLineId() {
        return salesOrderLineId;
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

    public UUID getBatchId() {
        return batchId;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public BigDecimal getUnitCost() {
        return unitCost;
    }

    /** This line's cost at money scale — the amount its share of the COGS entry carries. */
    public BigDecimal totalCost() {
        return quantity.multiply(unitCost).setScale(Money.SCALE, RoundingMode.HALF_UP);
    }

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof DeliveryLine that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return DeliveryLine.class.hashCode();
    }
}
