package com.oakebase.purchasing.internal.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One line of a {@link GoodsReceipt}. Append-only, like its parent — built only by
 * {@link GoodsReceipt#receive}/{@link GoodsReceipt#reverse}.
 *
 * <p>{@code quantity}/{@code unitCost} are already in the product's base unit — converted once, by
 * the service, before this line is built. {@code uomId} is display/challan-matching only, never
 * compared against {@code purchase_order_line}'s base-unit quantities (plan 12's "Why" — the
 * spurious {@code OVER_RECEIPT} a case-denominated order produced when compared against its
 * post-conversion receipt).
 *
 * <p>{@code purchaseOrderId} is denormalized from the parent {@code GoodsReceipt} — what makes the
 * composite foreign keys ({@code goods_receipt_line_grn_po_fk}, {@code _pol_po_fk}) possible, which
 * is what makes a cross-PO reference structurally impossible rather than merely service-checked.
 */
@Entity
@Table(name = "goods_receipt_line", schema = "purchasing")
public class GoodsReceiptLine {

    /** The nil-uuid sentinel for an untracked product — matches every other {@code batch_id}
     *  column in the codebase ({@code stock_balance}, {@code stock_movement},
     *  {@code stock_reservation}). */
    public static final UUID NIL_BATCH = UUID.fromString("00000000-0000-0000-0000-000000000000");

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "goods_receipt_id", nullable = false, updatable = false)
    private GoodsReceipt goodsReceipt;

    @Column(name = "purchase_order_id", nullable = false, updatable = false)
    private UUID purchaseOrderId;

    @Column(name = "purchase_order_line_id", nullable = false, updatable = false)
    private UUID purchaseOrderLineId;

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

    protected GoodsReceiptLine() {
    }

    GoodsReceiptLine(GoodsReceipt goodsReceipt, UUID purchaseOrderId, UUID purchaseOrderLineId,
                     int lineNo, UUID productId, UUID uomId, UUID batchId, BigDecimal quantity,
                     BigDecimal unitCost) {
        this.goodsReceipt = goodsReceipt;
        this.purchaseOrderId = purchaseOrderId;
        this.purchaseOrderLineId = purchaseOrderLineId;
        this.lineNo = (short) lineNo;
        this.productId = productId;
        this.uomId = uomId;
        this.batchId = batchId == null ? NIL_BATCH : batchId;
        this.quantity = quantity;
        this.unitCost = unitCost;
    }

    public UUID getId() {
        return id;
    }

    public UUID getGoodsReceiptId() {
        return goodsReceipt.getId();
    }

    public UUID getPurchaseOrderId() {
        return purchaseOrderId;
    }

    public UUID getPurchaseOrderLineId() {
        return purchaseOrderLineId;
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

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof GoodsReceiptLine that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return GoodsReceiptLine.class.hashCode();
    }
}
