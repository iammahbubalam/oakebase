# W-052 — Stock on hand

## Status
BLOCKED

## System
Feature modules

## Objective
Show what is in a warehouse (quantity on hand, reserved, available, value).

## Context
`GET /inventory/balances` needs both warehouse **and** product today (G-9).

## Scope
- per-warehouse list once Q-B05 lands
- until then: a single-product lookup on the product page ("stock in each warehouse") is possible only one warehouse at a time — not built

## Non-goals
- valuation reports (deferred)

## Depends on
**Q-B05**; W-047.

## Backend endpoints
- `GET /api/v1/inventory/balances?warehouseId*&productId*&batchId` — Stock balances (warehouse + product) — INVENTORY.READ (filters) @ warehouse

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
After Q-B05: *Stock* for WH-MAIN lists the adjusted product with on hand 100.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
Q-B05, Q-07

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
