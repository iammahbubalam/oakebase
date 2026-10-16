/**
 * <strong>inventory</strong> module — the stock ledger. {@code stock_movement} is the sole source
 * of truth (spec §8.1); {@code stock_balance} is a derived cache the ledger can always rebuild
 * (test 2); {@code batch} is master-data-shaped, its own three-state lifecycle.
 *
 * <p>Public contract lives in {@code inventory.api}. Everything under {@code inventory.internal}
 * is module-private: no other module may reference it, and the boundary test enforces that.
 *
 * <p><strong>Books.</strong> The module that owns a business document posts that document's journal entry; a stock
 * movement with no owning document - an adjustment, an in-transit write-off - is {@code inventory}'s own, and it posts it
 * (core plan 26: {@code StockPostingPolicy} decides the accounts, {@code StockJournal} posts, in the same transaction).
 * That is why {@code inventory} depends on {@code accounting}.
 *
 * <p>{@code stock_reservation} is a hold against {@code stock_balance.quantity_reserved} — mutable
 * and {@code @Version}'d, not a ledger row (plan 11, {@code docs/core/plans/11-stock-reservation.md}).
 * Plan 09 deferred it; it landed here with FEFO allocation, the two expiry sweeps, and
 * {@code ReservationService}/{@code ReservationQuery} in {@code inventory.api}.
 */
package com.oakebase.inventory;
