package com.oakebase.inventory.internal.domain;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

import static com.oakebase.inventory.internal.error.InventoryError.INSUFFICIENT_STOCK;

/**
 * The current on-hand quantity for one (warehouse, product, batch) — a cache the ledger can
 * always rebuild (spec §8.2, test 2), never itself the source of truth. Not master data: no code,
 * no status, no archive/activate. {@code @Version} only, for the concurrency mechanism spec §14.2
 * names.
 *
 * <p>Every mutating method here is called from inside a row lock the service already holds
 * ({@code SELECT ... FOR UPDATE} — see {@code InventoryService}); {@code @Version} is the second,
 * belt-and-braces layer, catching a write from anywhere that ever bypasses the lock.
 */
@Entity
@Table(name = "stock_balance", schema = "inventory")
@IdClass(StockBalanceId.class)
public class StockBalance {

    /** batch_id's value for an untracked product — NULL cannot be part of a primary key. */
    public static final UUID NIL_BATCH = UUID.fromString("00000000-0000-0000-0000-000000000000");

    private static final int COST_SCALE = 4;

    @Id
    @Column(name = "warehouse_id", updatable = false)
    private UUID warehouseId;

    @Id
    @Column(name = "product_id", updatable = false)
    private UUID productId;

    @Id
    @Column(name = "batch_id", updatable = false)
    private UUID batchId;

    @Column(name = "quantity_on_hand", nullable = false)
    private BigDecimal quantityOnHand = BigDecimal.ZERO;

    @Column(name = "quantity_reserved", nullable = false)
    private BigDecimal quantityReserved = BigDecimal.ZERO;

    @Column(name = "avg_unit_cost", nullable = false)
    private BigDecimal avgUnitCost = BigDecimal.ZERO;

    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "total_value", insertable = false, updatable = false)
    private BigDecimal totalValue;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected StockBalance() {
    }

    private StockBalance(UUID warehouseId, UUID productId, UUID batchId) {
        this.warehouseId = warehouseId;
        this.productId = productId;
        this.batchId = batchId;
    }

    /** A zero balance, the row created lazily the first time a movement touches this triple. */
    public static StockBalance zero(UUID warehouseId, UUID productId, UUID batchId) {
        return new StockBalance(warehouseId, productId, batchId);
    }

    /**
     * Applies a receiving movement: increases on-hand and recomputes the moving weighted average
     * (spec §8.5). {@code quantity} must be positive — the caller (the movement's own constructor)
     * has already proven the sign.
     */
    public void receive(BigDecimal quantity, BigDecimal unitCost) {
        BigDecimal existingQty = quantityOnHand;
        BigDecimal newQty = existingQty.add(quantity);

        // new_avg = (existing_qty * existing_avg + received_qty * received_cost) / new_qty.
        // newQty is positive here because quantity > 0 always (a receipt never decreases on-hand),
        // so existingQty + quantity > existingQty >= any negative floor — the only way this
        // denominator is <= 0 is existingQty was already negative (a negative-stock warehouse) by
        // more than this receipt covers, an edge case defended by falling back to the received
        // cost outright rather than dividing by a non-positive number.
        if (newQty.signum() <= 0) {
            avgUnitCost = unitCost.setScale(COST_SCALE, RoundingMode.HALF_UP);
        } else {
            BigDecimal existingValue = existingQty.multiply(avgUnitCost);
            BigDecimal receivedValue = quantity.multiply(unitCost);
            avgUnitCost = existingValue.add(receivedValue)
                    .divide(newQty, COST_SCALE, RoundingMode.HALF_UP);
        }
        quantityOnHand = newQty;
    }

    /**
     * Applies an issuing movement: decreases on-hand. {@code quantity} is negative — this is the
     * raw movement quantity, added directly, exactly mirroring the ledger's own sign convention.
     * {@code avgUnitCost} is left unchanged (spec §8.5 — only a receipt moves the average).
     *
     * @param allowNegative this warehouse's policy, read by the caller from {@code organization}
     * @throws DomainException {@code INVENTORY.INSUFFICIENT_STOCK} if this would drive on-hand
     *                          below zero and the policy denies it
     */
    public void issue(BigDecimal quantity, boolean allowNegative) {
        BigDecimal newQty = quantityOnHand.add(quantity);
        if (newQty.signum() < 0 && !allowNegative) {
            throw new DomainException(INSUFFICIENT_STOCK,
                    "on hand " + quantityOnHand + ", requested " + quantity.abs()
                            + " — this warehouse does not permit negative stock");
        }
        quantityOnHand = newQty;
    }

    /** Compared inside the writing transaction — see {@code AuditableEntity.requireVersion}. */
    public void requireVersion(long expected) {
        if (version != expected) {
            throw new DomainException(CommonError.VERSION_CONFLICT,
                    "the balance changed since it was loaded; retry the operation");
        }
    }

    public UUID getWarehouseId() {
        return warehouseId;
    }

    public UUID getProductId() {
        return productId;
    }

    public UUID getBatchId() {
        return batchId;
    }

    public BigDecimal getQuantityOnHand() {
        return quantityOnHand;
    }

    public BigDecimal getQuantityReserved() {
        return quantityReserved;
    }

    public BigDecimal getAvgUnitCost() {
        return avgUnitCost;
    }

    public BigDecimal getTotalValue() {
        return totalValue;
    }

    public long getVersion() {
        return version;
    }
}
