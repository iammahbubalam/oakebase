package com.oakebase.inventory.api.command;

import com.oakebase.inventory.api.view.StockMovementView;

/**
 * How another module posts a movement this one has no HTTP endpoint for. Lives in {@code api/command}
 * with {@link PostMovementCommand}, the record it accepts — one contract, one package (guide §1).
 *
 * <p>Deliberately does not check authorization: a published {@code api} method is a
 * module-to-module contract, called on behalf of a caller the other module has already
 * authorized — same reasoning as {@code LocationQuery}. The other module also owns
 * {@code Idempotency-Key} at its own endpoint and passes a de-duplicated request through; this
 * method does not re-do that. It still enforces the invariants that are genuinely its own —
 * sign matches type, quantity non-zero, negative-stock policy, batch-tracked/active, and that the
 * product belongs to the location's organization.
 */
public interface StockLedger {

    /** Locks and updates one {@code stock_balance} row per call. A caller posting several
     *  movements in one command — a multi-line receipt or delivery — MUST call this in
     *  {@code (productId, batchId)} order, not request/line order: every lock-acquisition path in
     *  this codebase that touches {@code stock_balance} (reservation, consumption, and now every
     *  {@code stockLedger.post} call site) follows this one fixed order, so that two concurrent
     *  callers touching an overlapping set of rows always contend for them in the same sequence and
     *  never deadlock. Violating this convention silently works until two callers' row sets overlap
     *  and land in different orders — module-auditor/definition-of-done-auditor, sixth pass, found
     *  this live in {@code purchasing}, which never adopted the convention {@code sales} settled on
     *  over rounds 3-5.
     *  @throws com.oakebase.platform.api.error.DomainException on any invariant violation */
    StockMovementView post(PostMovementCommand command);

    /**
     * Undoes an earlier {@code RECEIPT} that should never have been booked — a goods receipt
     * reversal. {@code command.movementType()} must be {@code ISSUE}. Unlike {@link #post}, the
     * reserved amount is not a floor and the batch may be {@code EXPIRED}/{@code BLOCKED}: the goods
     * being removed never existed, so no order's hold is being taken. Holds are left untouched and
     * may end above on-hand (the order finds out at delivery). The location's negative-stock policy
     * still applies. Same {@code (productId, batchId)} lock-order rule as {@link #post}.
     *
     * @throws com.oakebase.platform.api.error.DomainException on any invariant violation
     */
    StockMovementView reverseReceipt(PostMovementCommand command);

    /**
     * Puts back stock that left this same location and is coming back - a delivery reversal. A {@code RECEIPT},
     * like {@link #post}, except that the location's {@code HOLD_STOCK} capability is not asked: it decides
     * whether <em>new</em> stock may arrive, and switching it off must never strand stock already taken out
     * (rule 18, core plan 25). Same {@code (productId, batchId)} lock-order rule as {@link #post}.
     *
     * @throws com.oakebase.platform.api.error.DomainException on any invariant violation
     */
    StockMovementView returnToStock(PostMovementCommand command);
}
