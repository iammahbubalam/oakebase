/**
 * <strong>inventory</strong> module — the stock ledger. {@code stock_movement} is the sole source
 * of truth (spec §8.1); {@code stock_balance} is a derived cache the ledger can always rebuild
 * (test 2); {@code batch} is master-data-shaped, its own three-state lifecycle.
 *
 * <p>Public contract lives in {@code inventory.api}. Everything under {@code inventory.internal}
 * is module-private: no other module may reference it, and the boundary test enforces that.
 *
 * <p>{@code stock_reservation} is deliberately not here — see {@code docs/plans/09-inventory.md}'s
 * "Why" for the reasoning: it arrives in its own plan, closer to when {@code sales} needs it.
 */
package com.oakebase.inventory;
