/**
 * <strong>supplier</strong> module — the sourcing/vendor master. Lean and deliberately so: name,
 * identity documents, settlement details, addresses, contacts. No balance, no exposure — what is
 * owed to a supplier is {@code accounting}'s AP ledger, tagged with a supplier id (rule 1).
 *
 * <p>Public contract lives in {@code supplier.api}. Everything under {@code supplier.internal}
 * is module-private: no other module may reference it, and the boundary test enforces that.
 *
 * <p>Deliberately separate from {@code customer} — see {@code CLAUDE.md}'s module map and
 * {@code docs/PROGRESS.md}'s decision log, 2026-09-08, for why. See
 * {@code docs/plans/06-supplier.md}.
 */
package com.oakebase.supplier;
