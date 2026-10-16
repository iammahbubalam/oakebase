# W-050 — Stock movement ledger

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
IN_PROGRESS

## System
Feature modules

## Objective
Browse a warehouse's movements with product, reason and date filters.

## Context
Cursor list `{items, nextCursor}` (core plan 18d) of `StockMovementListView` — with product code and name (core plan 19b).

## Scope
- list per warehouse; filters product, reason, from/to (URL)
- link to the source document when the backend provides one

## Non-goals
- editing (append-only)

## Depends on
W-048.

## Backend endpoints
- `GET /api/v1/inventory/movements?warehouseId*&productId&reasonCode&from&to&cursor&limit` → 200 `CursorPageStockMovementListView` — INVENTORY.READ (filters) @ warehouse

## Business rules
`INVENTORY.READ` at the warehouse; movement types RECEIPT, ISSUE, ADJUSTMENT_IN/OUT, TRANSFER_IN/OUT.

## Server / client
Pattern *List* (`ui-ux-patterns.md` §1): server page + rows; client load-more footer and any filter control.

## Data flow
Door 1 + 2 (cursor list).

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Organization id from the resolved route, never a form field; buttons hidden by `can()`, the backend decides.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/inventory/movements/page.tsx`

## Acceptance
- filters in the URL; load more works

## Tests
Component.

## Manual check
After W-048/W-049, *Movements* for WH-MAIN shows the adjustment and the transfer out, newest first.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—

## Audit 2026-10-10 — status set back to IN_PROGRESS (historical: the gaps below were found then; the slice notes at the end say what was fixed since)
See `../audit-2026-10-10.md` (findings C1–C6, M1–M8). Open gaps for this task:
- CRASH: `/inventory/movements` throws ZodError (required filter strings parsed with `.parse`). Use parseSearchParams. Filter by raw Product ID text; no source-document link; compares error `message` not `code`; org-scope-only permission. No completion notes.
- **Slice A (2026-10-10): crash fixed (parseSearchParams, code-based errors, shared cache key); e2e added. Still open: product picker instead of raw ID, source-document link, org-scope permission, completion notes.**

## Slice notes since the audit (kept when the file was restored, 2026-10-11)
- **Slice C: warehouse choices filtered by the user's grant; page opens for warehouse-scoped staff.**
