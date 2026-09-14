package com.oakebase.inventory.internal.domain;

import com.oakebase.inventory.api.type.ReservationStatus;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.jpa.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static com.oakebase.inventory.internal.error.InventoryError.RESERVATION_EXPIRES_AT_NOT_FUTURE;
import static com.oakebase.inventory.internal.error.InventoryError.RESERVATION_NOT_ACTIVE;
import static com.oakebase.inventory.internal.error.InventoryError.RESERVATION_QUANTITY_EXCEEDS_HELD;

/**
 * A hold against on-hand stock — mutable, {@code @Version}, never {@code forbid_mutation}'d (plan
 * 11): a reservation's whole point is to change state, the same shape as {@link Batch}, not a
 * member of rule 3's append-only list.
 *
 * <p>{@code quantity} never changes after creation — it is what this hold was originally for.
 * {@code quantityConsumed} tracks how much of it {@link #consume} has drawn down so far, so a
 * partial delivery leaves the row {@code ACTIVE} with the true remainder still owed to
 * {@code stock_balance.quantity_reserved}, rather than forcing every consume to be all-or-nothing
 * (plan 11's design review: a real order-to-cash day needs partial delivery, and the first draft's
 * all-or-nothing {@code consume} made it structurally impossible).
 */
@Entity
@Table(name = "stock_reservation", schema = "inventory")
public class Reservation extends AuditableEntity {

    @Column(name = "warehouse_id", nullable = false, updatable = false)
    private UUID warehouseId;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "batch_id", nullable = false, updatable = false)
    private UUID batchId;

    @Column(name = "quantity", nullable = false, updatable = false)
    private BigDecimal quantity;

    @Column(name = "quantity_consumed", nullable = false)
    private BigDecimal quantityConsumed = BigDecimal.ZERO;

    @Column(name = "source_doc_type", nullable = false, updatable = false, length = 50)
    private String sourceDocType;

    @Column(name = "source_doc_id", nullable = false, updatable = false)
    private UUID sourceDocId;

    @Column(name = "source_doc_line_id", nullable = false, updatable = false)
    private UUID sourceDocLineId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ReservationStatus status = ReservationStatus.ACTIVE;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    protected Reservation() {
    }

    private Reservation(UUID warehouseId, UUID productId, UUID batchId, BigDecimal quantity,
                        String sourceDocType, UUID sourceDocId, UUID sourceDocLineId,
                        Instant expiresAt) {
        this.warehouseId = warehouseId;
        this.productId = productId;
        this.batchId = batchId;
        this.quantity = quantity;
        this.sourceDocType = sourceDocType;
        this.sourceDocId = sourceDocId;
        this.sourceDocLineId = sourceDocLineId;
        this.expiresAt = expiresAt;
    }

    /**
     * One row of a {@code reserve()} call — {@code ReservationServiceImpl} builds one of these per
     * batch FEFO drew from. {@code quantity} must be positive (also a {@code CHECK}); {@code
     * expiresAt} must be strictly after {@code now} (the timezone-slip guard the design review
     * asked for — a past instant would sweep on the very next run with nothing telling the caller).
     */
    public static Reservation hold(UUID warehouseId, UUID productId, UUID batchId,
                                   BigDecimal quantity, String sourceDocType, UUID sourceDocId,
                                   UUID sourceDocLineId, Instant expiresAt, Instant now) {
        if (quantity == null || quantity.signum() <= 0) {
            throw new IllegalArgumentException("quantity must be positive");
        }
        if (expiresAt == null || !expiresAt.isAfter(now)) {
            throw new DomainException(RESERVATION_EXPIRES_AT_NOT_FUTURE,
                    "expiresAt must be strictly after " + now + ", was " + expiresAt);
        }
        return new Reservation(warehouseId, productId, batchId, quantity, sourceDocType,
                sourceDocId, sourceDocLineId, expiresAt);
    }

    /** What's still owed to {@code stock_balance.quantity_reserved} for this row. */
    public BigDecimal remaining() {
        return quantity.subtract(quantityConsumed);
    }

    /**
     * @param requestedQuantity {@code null} means "all of what's left." Transitions to
     *                          {@link ReservationStatus#CONSUMED} only once nothing remains.
     * @return the amount actually consumed — the caller applies exactly this to the balance row
     *         via {@link StockBalance#consumeReservation}.
     * @throws DomainException RESERVATION_NOT_ACTIVE if not currently {@code ACTIVE};
     *                         RESERVATION_QUANTITY_EXCEEDS_HELD if {@code requestedQuantity}
     *                         exceeds what's still held
     */
    public BigDecimal consume(BigDecimal requestedQuantity) {
        requireActive();
        BigDecimal remaining = remaining();
        BigDecimal amount = requestedQuantity == null ? remaining : requestedQuantity;
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("consume quantity must be positive");
        }
        if (amount.compareTo(remaining) > 0) {
            throw new DomainException(RESERVATION_QUANTITY_EXCEEDS_HELD,
                    "requested " + amount + " but only " + remaining + " is still held on this hold");
        }
        quantityConsumed = quantityConsumed.add(amount);
        if (quantityConsumed.compareTo(quantity) == 0) {
            status = ReservationStatus.CONSUMED;
        }
        return amount;
    }

    /**
     * A no-op — not an error — when already {@link ReservationStatus#RELEASED} or
     * {@link ReservationStatus#EXPIRED}: the post-condition ("no active hold, stock already
     * returned") is already true for both, and an order-cancel command must be able to call this
     * unconditionally without first checking status (plan 11's design review: a cancel arriving
     * after the reservation swept must not fail).
     *
     * @return the amount actually released — zero for the no-op case, so the caller knows whether
     *         to touch the balance row at all
     * @throws DomainException RESERVATION_NOT_ACTIVE if {@link ReservationStatus#CONSUMED} — the
     *                         goods are already gone; that needs a return, not a release
     */
    public BigDecimal release() {
        if (status == ReservationStatus.RELEASED || status == ReservationStatus.EXPIRED) {
            return BigDecimal.ZERO;
        }
        requireActive();
        BigDecimal remaining = remaining();
        status = ReservationStatus.RELEASED;
        return remaining;
    }

    /**
     * Called only by {@code ReservationExpirySweeper} — no public HTTP or published-API path.
     *
     * @return the amount actually expired, for the sweeper to give back to the balance row
     */
    public BigDecimal expire() {
        requireActive();
        BigDecimal remaining = remaining();
        status = ReservationStatus.EXPIRED;
        return remaining;
    }

    private void requireActive() {
        if (status != ReservationStatus.ACTIVE) {
            throw new DomainException(RESERVATION_NOT_ACTIVE,
                    "reservation is " + status + ", not ACTIVE");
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

    public BigDecimal getQuantity() {
        return quantity;
    }

    public BigDecimal getQuantityConsumed() {
        return quantityConsumed;
    }

    public String getSourceDocType() {
        return sourceDocType;
    }

    public UUID getSourceDocId() {
        return sourceDocId;
    }

    public UUID getSourceDocLineId() {
        return sourceDocLineId;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
