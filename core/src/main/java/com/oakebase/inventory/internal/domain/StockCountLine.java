package com.oakebase.inventory.internal.domain;

import com.oakebase.inventory.api.type.AdjustmentReason;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.UuidGenerator;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/** One product (and batch) on a {@link StockCount}. Created and frozen only by the aggregate. */
@Entity
@Table(name = "stock_count_line", schema = "inventory")
public class StockCountLine {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "stock_count_id", nullable = false, updatable = false)
    private StockCount stockCount;

    @Column(name = "line_no", nullable = false, updatable = false)
    private short lineNo;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "batch_id", nullable = false, updatable = false)
    private UUID batchId;

    @Column(name = "counted_quantity")
    private BigDecimal countedQuantity;

    @Column(name = "unit_cost")
    private BigDecimal unitCost;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason_code", length = 30)
    private AdjustmentReason reason;

    @Column(name = "expected_quantity")
    private BigDecimal expectedQuantity;

    @Column(name = "booked_variance")
    private BigDecimal bookedVariance;

    @Column(name = "booked_unit_cost")
    private BigDecimal bookedUnitCost;

    protected StockCountLine() {
    }

    StockCountLine(StockCount stockCount, int lineNo, UUID productId, UUID batchId, @Nullable BigDecimal countedQuantity,
                   @Nullable BigDecimal unitCost, @Nullable AdjustmentReason reason) {
        this.stockCount = Objects.requireNonNull(stockCount, "stockCount");
        this.lineNo = (short) lineNo;
        this.productId = Objects.requireNonNull(productId, "productId");
        this.batchId = Objects.requireNonNull(batchId, "batchId");
        this.countedQuantity = countedQuantity;
        this.unitCost = unitCost;
        this.reason = reason;
    }

    boolean isCounted() {
        return countedQuantity != null;
    }

    void freeze(StockCount.Booked booked) {
        this.expectedQuantity = booked.expectedQuantity();
        this.bookedVariance = booked.variance();
        this.bookedUnitCost = booked.unitCost();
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

    public UUID getBatchId() {
        return batchId;
    }

    public @Nullable BigDecimal getCountedQuantity() {
        return countedQuantity;
    }

    public @Nullable BigDecimal getUnitCost() {
        return unitCost;
    }

    /** The reason given for a shortage, or {@code null} (recorded as a recount). */
    public @Nullable AdjustmentReason getReason() {
        return reason;
    }

    public @Nullable BigDecimal getExpectedQuantity() {
        return expectedQuantity;
    }

    public @Nullable BigDecimal getBookedVariance() {
        return bookedVariance;
    }

    public @Nullable BigDecimal getBookedUnitCost() {
        return bookedUnitCost;
    }
}
