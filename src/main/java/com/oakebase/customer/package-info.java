/**
 * <strong>customer</strong> module — the foundation a future CRM gets built on top of, not the CRM
 * itself: identity, a pipeline stage (lead → prospect → customer → inactive), source tracking
 * (including e-commerce, for a not-yet-built integration to land in), an owner, an activity log,
 * and credit policy. No exposure — what a customer owes is {@code accounting}'s AR ledger, tagged
 * with a customer id (rule 1).
 *
 * <p>Public contract lives in {@code customer.api}. Everything under {@code customer.internal}
 * is module-private: no other module may reference it, and the boundary test enforces that.
 *
 * <p>Deliberately separate from {@code supplier} — see {@code CLAUDE.md}'s module map and
 * {@code docs/PROGRESS.md}'s decision log, 2026-09-08, for why. See
 * {@code docs/plans/07-customer.md}.
 */
package com.oakebase.customer;
