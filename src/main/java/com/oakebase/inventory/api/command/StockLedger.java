package com.oakebase.inventory.api.command;

import com.oakebase.inventory.api.view.StockMovementView;

/**
 * How another module posts a movement this one has no HTTP endpoint for. Lives in {@code api/command}
 * with {@link PostMovementCommand}, the record it accepts — one contract, one package (guide §1).
 *
 * <p>Deliberately does not check authorization: a published {@code api} method is a
 * module-to-module contract, called on behalf of a caller the other module has already
 * authorized — same reasoning as {@code WarehouseQuery}. The other module also owns
 * {@code Idempotency-Key} at its own endpoint and passes a de-duplicated request through; this
 * method does not re-do that. It still enforces the invariants that are genuinely its own —
 * sign matches type, quantity non-zero, negative-stock policy, batch-tracked/active, and that the
 * product belongs to the warehouse's organization.
 */
public interface StockLedger {

    /** @throws com.oakebase.platform.api.error.DomainException on any invariant violation */
    StockMovementView post(PostMovementCommand command);
}
