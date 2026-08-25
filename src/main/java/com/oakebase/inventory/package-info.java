/**
 * <strong>inventory</strong> module — Stock ledger, derived balances, reservations and batches. Source of truth for quantity.
 *
 * <p>Public contract lives in {@code inventory.api}. Everything under {@code inventory.internal}
 * is module-private: no other module may reference it, and the boundary test enforces that.
 *
 * <p>See {@code docs/architecture/02-architecture-specification.md} §5.
 */
package com.oakebase.inventory;
