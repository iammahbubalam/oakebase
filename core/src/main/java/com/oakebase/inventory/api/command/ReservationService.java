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
     * Posts an ISSUE for exactly {@code reservationId}'s own batch, drawing down its hold — the
     * reserved floor does not apply, the stock was set aside for this. The warehouse's negative-stock
     * policy does: since plan 17 a recorded loss can leave on-hand below what is held, so a hold is
     * no longer proof the goods are still there. {@code command.quantity()} may be less than what
     * the reservation still holds; the remainder stays {@code ACTIVE}.
     *
     * <p><strong>Not idempotent — the same contract as {@link StockLedger#post}, and for the same
     * reason.</strong> Two identical calls post two separate {@code ISSUE} movements into an
     * append-only ledger (rule 3): there is no de-duplication here, because this is a
     * module-to-module contract with no {@code Idempotency-Key} of its own. The calling module
     * (eventually {@code sales}) owns request de-duplication at its own endpoint before calling
     * this, exactly as {@code purchasing}/{@code sales} will for {@code StockLedger.post}.
     *
     * @throws com.oakebase.platform.api.error.DomainException
     *         {@code INVENTORY.RESERVATION_NOT_FOUND}, {@code INVENTORY.RESERVATION_NOT_ACTIVE},
     *         {@code INVENTORY.RESERVATION_QUANTITY_EXCEEDS_HELD},
     *         {@code INVENTORY.RESERVATION_CONCURRENTLY_MODIFIED} if another call changed this
     *         same reservation at the same moment — safe to retry,
     *         {@code INVENTORY.INSUFFICIENT_STOCK} if the held goods are no longer on hand (a loss
     *         was recorded after the hold was taken) and the warehouse does not allow negative stock
     */
    StockMovementView consume(UUID reservationId, ConsumeReservationCommand command);

    /**
     * Gives the held quantity back. A no-op — not an error — on a reservation already
     * {@code RELEASED} or {@code EXPIRED}, so an order-cancel command can call this unconditionally
     * — which also makes {@code release} idempotent by construction, unlike {@link #consume}.
     *
     * <p>Deliberately does <strong>not</strong> check that the warehouse/product are still active,
     * unlike {@link #consume} — cancelling a hold never needs to deliver anything, so there is
     * nothing an archived warehouse or product should block here.
     *
     * @throws com.oakebase.platform.api.error.DomainException
     *         {@code INVENTORY.RESERVATION_NOT_FOUND}; {@code INVENTORY.RESERVATION_NOT_ACTIVE} only
     *         for a {@code CONSUMED} reservation — the goods are already gone;
     *         {@code INVENTORY.RESERVATION_CONCURRENTLY_MODIFIED} if another call changed this
     *         same reservation at the same moment — safe to retry
     */
    void release(UUID reservationId);

    /**
     * Locks, in {@code batchId} order, every {@code stock_balance} row that exists for this
     * product/warehouse right now — a superset of what {@link #reserve} itself would actually draw
     * from (this locks every existing batch, including expired, blocked and zero-quantity ones;
     * {@code reserve} only ever draws from the subset that's active and above the shelf-life floor).
     * That superset is exactly what makes calling this first safe: it's guaranteed to already cover
     * whatever candidate set a later {@code reserve} call on the same product would separately want,
     * whichever ones those turn out to be. Reserves nothing and reads nothing back; it exists purely
     * so a caller about to do other locking work for this same product (post a stock movement, for
     * instance) can take this lock <em>first</em>, before that other work, instead of after.
     *
     * <p>Why this matters: a caller that locks one of a product's batches for an unrelated reason
     * and only reaches {@link #reserve} afterward can have {@code reserve}'s own internal batch-id
     * ordering invert against a concurrent caller doing the reverse — one transaction ends up
     * holding batch A wanting batch B while another holds B wanting A, a genuine deadlock, even
     * though each individual call is internally well-ordered (module-auditor, fifth pass, live:
     * {@code sales.DeliveryService.doReverse} posting a stock receipt into one batch, then calling
     * {@code reserve} afterward to re-establish the order's hold, deadlocked against a concurrent
     * {@code confirm} this exact way). Calling this method first, for every product the caller is
     * about to touch, makes that caller's own first lock already cover everything a later
     * {@code reserve} call on the same product would additionally want — so that later call finds
     * its own candidates already held by the same transaction and does not block on them.
     *
     * <p><strong>Limit:</strong> this can only lock rows that exist when it runs. A balance row for a
     * batch first received into this warehouse after this call, but before the later {@code reserve}
     * (a transfer-in of an older batch, committed by another transaction in that window), is not
     * covered; {@code reserve} then locks it after rows this transaction already holds, and a
     * concurrent caller can still deadlock against it. PostgreSQL detects the cycle and aborts one
     * side, which surfaces as a retryable {@code COMMON.CONCURRENT_CONTENTION} — never corrupt data.
     * Closing it fully needs one lock per (warehouse, product) taken first by every stock-touching
     * command — tracked in {@code docs/core/BACKLOG.md} (module-auditor, sixth pass).
     */
    void lockCandidateBalances(UUID warehouseId, UUID productId);
}
