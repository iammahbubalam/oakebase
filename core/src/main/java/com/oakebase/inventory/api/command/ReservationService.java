package com.oakebase.inventory.api.command;

import com.oakebase.inventory.api.view.StockMovementView;
import com.oakebase.inventory.api.view.StockReservationView;

import java.util.List;
import java.util.UUID;

/**
 * How {@code sales} holds stock against a confirmed order, and later draws it down or gives it
 * back (spec §8.3). Lives in {@code api/command} with the records it accepts — one contract, one
 * package (guide §1).
 *
 * <p>Deliberately does not check authorization — same reasoning as {@link StockLedger}: a
 * published {@code api} method is a module-to-module contract, called on behalf of a caller the
 * other module has already authorized. No HTTP endpoint exists for any of these three (plan 11):
 * a reservation only ever makes sense tied to an order that does not exist yet, so there is no
 * standalone admin action to expose.
 */
public interface ReservationService {

    /**
     * May return more than one row — FEFO can split a batch-tracked product's request across
     * several batches when the earliest-expiry one alone cannot cover it.
     *
     * @throws com.oakebase.platform.api.error.DomainException
     *         {@code INVENTORY.INSUFFICIENT_STOCK} if the total requested cannot be covered —
     *         nothing is written; {@code INVENTORY.RESERVATION_EXPIRES_AT_NOT_FUTURE} if
     *         {@code command.expiresAt()} is not strictly in the future
     */
    List<StockReservationView> reserve(ReserveStockCommand command);

    /**
     * Posts an ISSUE for exactly {@code reservationId}'s own batch, drawing down its hold rather
     * than checking against on-hand the way an unreserved issue would — the stock is already set
     * aside. {@code command.quantity()} may be less than what the reservation still holds; the
     * remainder stays {@code ACTIVE}.
     *
     * @throws com.oakebase.platform.api.error.DomainException
     *         {@code INVENTORY.RESERVATION_NOT_FOUND}, {@code INVENTORY.RESERVATION_NOT_ACTIVE},
     *         {@code INVENTORY.RESERVATION_QUANTITY_EXCEEDS_HELD}
     */
    StockMovementView consume(UUID reservationId, ConsumeReservationCommand command);

    /**
     * Gives the held quantity back. A no-op — not an error — on a reservation already
     * {@code RELEASED} or {@code EXPIRED}, so an order-cancel command can call this unconditionally.
     *
     * @throws com.oakebase.platform.api.error.DomainException
     *         {@code INVENTORY.RESERVATION_NOT_FOUND}; {@code INVENTORY.RESERVATION_NOT_ACTIVE} only
     *         for a {@code CONSUMED} reservation — the goods are already gone
     */
    void release(UUID reservationId);
}
