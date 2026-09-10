package com.oakebase.inventory.api;

import com.oakebase.inventory.api.command.PostMovementCommand;
import com.oakebase.inventory.api.view.StockMovementView;

/**
 * How another module posts a movement this one has no HTTP endpoint for.
 *
 * <p>Deliberately does not check authorization: a published {@code api} method is a
 * module-to-module contract, called on behalf of a caller the other module has already
 * authorized — same reasoning as {@code WarehouseQuery}. It also does not check the negative-stock
 * or batch-required guards' organization/warehouse existence — the caller ({@code purchasing},
 * {@code sales}) already validated the document these movements come from; this module still
 * enforces the invariants that are genuinely its own (sign matches type, quantity non-zero,
 * negative-stock policy, batch-tracked/active).
 */
public interface StockLedger {

    /** @throws com.oakebase.platform.api.error.DomainException on any invariant violation */
    StockMovementView post(PostMovementCommand command);
}
