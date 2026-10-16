# W-052 — Stock on hand

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
IN_PROGRESS

## System
Feature modules

## Objective
Show what is in a warehouse (quantity on hand, reserved, available, value).

## Context
`GET /inventory/balances?warehouseId=` without `productId` now returns a cursor page of the warehouse's balances with product names (core plan 19d); `includeEmpty` shows zero rows too.

## Scope
- per-warehouse stock list (product, batch, on hand, reserved, available, average cost, value) with search by product in the URL if the backend filter allows, else by scrolling
- phone-capable (ADR-014)

## Non-goals
- valuation reports (deferred)

## Depends on
W-047.

## Backend endpoints
- `GET /api/v1/inventory/balances?warehouseId*&productId&batchId&includeEmpty&cursor&limit` → 200 `CursorPageStockBalanceListView` — INVENTORY.READ (filters) @ warehouse

## Business rules
Available = on hand − reserved, never below 0 (plan 17: `GREATEST(on_hand − reserved, 0)`); moving weighted average cost.

## Server / client
Pattern *List* (`ui-ux-patterns.md` §1): server page + rows; client load-more footer and any filter control.

## Data flow
Door 1 + 2.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Organization id from the resolved route, never a form field; buttons hidden by `can()`, the backend decides.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/inventory/stock/page.tsx`

## Acceptance
- numbers match the backend exactly (no client arithmetic)

## Tests
Component.

## Manual check
As `demo.store`, open *Inventory → Stock* → the demo warehouse's dairy stock with batches; values match `GET /api/v1/inventory/balances?warehouseId=…` exactly.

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
- No completion notes. `stockFiltersSchema.parse` throws on bad URL; full `zod` import (ADR-019); org-scope-only permission (warehouse staff blocked); `warehouses[0]!` without proof comment.
- **Slice A: URL parsing fixed (no throw), zod/mini, `!` removed, e2e opens it. Still open: org-scope permission, completion notes.**

## Slice notes since the audit (kept when the file was restored, 2026-10-11)
- **Slice C: same - scope-aware read, per-warehouse choices.**
