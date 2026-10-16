# W-051 — Reservations view

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW

## System
Feature modules

## Objective
See stock held for confirmed sales orders in a warehouse.

## Context
Ops visibility only — reservations are created/consumed by sales, never by hand. Cursor list (core plan 18d).

## Scope
- list per warehouse; filters product, status

## Non-goals
- creating/releasing reservations (no endpoint by design)

## Depends on
W-061.

## Backend endpoints
- `GET /api/v1/inventory/reservations?warehouseId*&productId&status&cursor&limit` → 200 `CursorPageStockReservationView` — INVENTORY.READ (filters) @ warehouse

## Business rules
`INVENTORY.READ` at the warehouse.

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
- add `src/app/(app)/[org]/inventory/reservations/page.tsx`

## Acceptance
- confirming a sales order shows its hold here

## Tests
Component.

## Manual check
Confirm a sales order (W-062) → *Reservations* for its warehouse lists the hold.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—

## Completion notes (plan F6, 2026-10-11)
Reservations at `/inventory/reservations` (Inventory hub card): one warehouse at a time, filters for status and product, reserved / delivered / still held per row, linked to the sales order. Movements and reservations now link their source document (`sourceDocumentHref`).
