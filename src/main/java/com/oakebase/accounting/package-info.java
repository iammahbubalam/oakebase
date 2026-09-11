/**
 * <strong>accounting</strong> module — the general ledger. One append-only notebook: every money
 * effect is one balanced entry (Σ debits = Σ credits). The chart of accounts, the fiscal
 * calendar, the journal, the posting engine, the AR/AP subledgers (journal lines tagged with a
 * customer or supplier id — not separate tables), and the trial balance.
 *
 * <p>Public contract lives in {@code accounting.api}. Everything under {@code accounting.internal}
 * is module-private. Depends on {@code organization} only — it stores {@code customer_id}/
 * {@code supplier_id} as plain uuids and does not read those modules (spec §5.1 footnote ¹).
 *
 * <p>{@code fixed-assets} (depreciation register) and {@code equity}/cap-table (ownership
 * register) are deliberately separate, later modules that post into or reference this ledger —
 * see {@code docs/plans/10-accounting.md}.
 */
package com.oakebase.accounting;
