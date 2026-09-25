package com.oakebase.inventory.internal.domain;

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
import java.util.Map;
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
     * Applies an <strong>unreserved</strong> issuing movement (a walk-in sale, a transfer-out) —
     * one that is not drawing down a reservation someone already holds. Decreases on-hand.
     * {@code quantity} is negative — this is the raw movement quantity, added directly, exactly
     * mirroring the ledger's own sign convention. {@code avgUnitCost} is left unchanged (spec §8.5 —
     * only a receipt moves the average). A recorded loss goes through {@link #adjustOut} instead.
     *
     * <p>Once anything is reserved on this row, {@code quantity_reserved} becomes an absolute floor
     * that this method will not cross, <strong>regardless</strong> of {@code allowNegative} —
     * refuse rather than hand a confirmed order's goods to another caller. {@code allowNegative} keeps its original, narrower meaning for the one case nothing
     * is reserved: whether on-hand may fall below zero at all. With no active reservation this
     * method is byte-for-byte the original check — {@code quantityReserved} is always {@code 0} in
     * that case, so the reservation floor and "below zero" coincide.
     *
     * <p>To draw down this row's own reservation instead — where dipping below the reserved amount
     * is exactly the point — use {@link #consumeReservation}, not this method.
     *
     * @param allowNegative this warehouse's policy, read by the caller from {@code organization}
     * @throws DomainException {@code INVENTORY.INSUFFICIENT_STOCK} if this would drive on-hand
     *                          below what's reserved, or (with nothing reserved) below zero while
     *                          the policy denies it — either way, details carry
     *                          onHand/reserved/available/requested
     */
    public void issue(BigDecimal quantity, boolean allowNegative) {
        BigDecimal newQty = quantityOnHand.add(quantity);
        boolean violatesReservation = quantityReserved.signum() > 0
                && newQty.compareTo(quantityReserved) < 0;
        boolean violatesNegativePolicy = quantityReserved.signum() == 0
                && newQty.signum() < 0 && !allowNegative;
        if (violatesReservation || violatesNegativePolicy) {
            throw insufficient(quantity);
        }
        quantityOnHand = newQty;
    }

    /**
     * Records a loss already found on the shelf — an {@code ADJUSTMENT_OUT} (wastage, damage,
     * theft, a recount). Unlike {@link #issue}, the reserved amount is <strong>not</strong> a floor:
     * the goods are already gone, and refusing to record that only makes the books disagree with
     * the shelf (plan 17, owner's decision 2026-09-25, reversing plan 11's refuse default).
     * Reservations are left untouched, so on-hand may end below reserved; the order holding them
     * finds out at delivery. Going below <em>zero</em> still follows the warehouse's policy.
     *
     * @throws DomainException {@code INVENTORY.INSUFFICIENT_STOCK} if this would drive on-hand
     *                          below zero while the policy denies it
     */
    public void adjustOut(BigDecimal quantity, boolean allowNegative) {
        BigDecimal newQty = quantityOnHand.add(quantity);
        if (newQty.signum() < 0 && !allowNegative) {
            throw insufficient(quantity);
        }
        quantityOnHand = newQty;
    }

    private DomainException insufficient(BigDecimal quantity) {
        return new DomainException(INSUFFICIENT_STOCK,
                "on hand " + quantityOnHand + ", reserved " + quantityReserved + ", requested "
                        + quantity.abs(),
                Map.of("onHand", quantityOnHand, "reserved", quantityReserved,
                        "available", quantityOnHand.subtract(quantityReserved),
                        "requested", quantity.abs()));
    }

    /**
     * Increases the hold on this row by {@code quantity} — {@link com.oakebase.inventory.internal.service.ReservationServiceImpl}
     * has already computed this as no more than what's actually available (on-hand minus what's
     * already reserved); this method trusts that and does not re-check it (plan 11: "reserved
     * cannot exceed on-hand" is enforced single-layer, in the service, the same reasoning V9 already
     * used for the negative-stock check itself — not a second guard here).
     */
    public void addReservation(BigDecimal quantity) {
        quantityReserved = quantityReserved.add(quantity);
    }

    /**
     * Gives back {@code quantity} of this row's hold with no other effect — a {@code release} or an
     * {@code expire}, where the goods never left. On-hand is untouched; only what was earmarked is.
     */
    public void removeReservation(BigDecimal quantity) {
        quantityReserved = quantityReserved.subtract(quantity);
    }

    /**
     * Draws down {@code quantity} of this row's own reservation <strong>and</strong> issues the
     * identical amount, together, as one change to this entity — the fix for the exact ordering bug
     * plan 11's design review caught live: doing these as two separate steps (decrement reserved,
     * then separately post an ISSUE) left an intermediate state where the now-dropped
     * {@code stock_balance_reserved_not_exceeding_on_hand} CHECK could see reserved exceed on-hand
     * and refuse the write, no matter which order the two steps ran in. As one field-level change
     * persisted in one {@code UPDATE}, there is no intermediate state for anything to observe.
     * Unlike {@link #issue}, the reservation floor does not apply — {@code quantity} was set aside
     * for exactly this by {@link #addReservation}. The negative-stock policy does: since plan 17 an
     * {@link #adjustOut} can leave on-hand below what's reserved, so a held quantity is no longer
     * proof the goods are still there. Without this check, delivering a full hold after a loss
     * would silently drive a deny-negative warehouse below zero.
     *
     * @throws DomainException {@code INVENTORY.INSUFFICIENT_STOCK} if this would drive on-hand
     *                          below zero while the policy denies it
     */
    public void consumeReservation(BigDecimal quantity, boolean allowNegative) {
        BigDecimal newQty = quantityOnHand.subtract(quantity);
        if (newQty.signum() < 0 && !allowNegative) {
            throw insufficient(quantity.negate());
        }
        quantityReserved = quantityReserved.subtract(quantity);
        quantityOnHand = newQty;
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
