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

/** One line of a {@link DirectPurchase}. Append-only, like its parent. */
@Entity
@Table(name = "direct_purchase_line", schema = "purchasing")
public class DirectPurchaseLine {

    public static final UUID NIL_BATCH = UUID.fromString("00000000-0000-0000-0000-000000000000");

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "direct_purchase_id", nullable = false, updatable = false)
    private DirectPurchase directPurchase;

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

    protected DirectPurchaseLine() {
    }

    DirectPurchaseLine(DirectPurchase directPurchase, int lineNo, UUID productId, UUID uomId,
                       UUID batchId, BigDecimal quantity, BigDecimal unitCost) {
        this.directPurchase = directPurchase;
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

    public BigDecimal getAmount() {
        return quantity.multiply(unitCost);
    }

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof DirectPurchaseLine that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return DirectPurchaseLine.class.hashCode();
    }
}
