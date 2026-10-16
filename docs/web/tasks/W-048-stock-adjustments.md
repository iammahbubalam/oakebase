# W-048 — Stock adjustment

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW

## System
Feature modules

## Objective
Record stock in or out with a reason (opening balance, wastage, damage, recount…).

## Context
A stock-ledger write: idempotent, append-only, posts to the ledger.

## Scope
- form: warehouse, product, batch (if batch-tracked), signed quantity or in/out choice, unit cost (for stock in), reason, detail, business date/time
- result shows the movement created

## Non-goals
- editing or deleting a movement (never — append-only)

## Depends on
W-013, W-020, W-037, W-047.

## Backend endpoints
- `POST /api/v1/inventory/adjustments` → 201 `StockMovementView` — INVENTORY.ADJUST @ warehouse — `Idempotency-Key` **required**

## Business rules
Reasons: WASTAGE, DAMAGE, PROCESS_LOSS, EXPIRY, THEFT, OPENING_BALANCE, CUSTOMER_RETURN, RECOUNT, OTHER; `INVENTORY.ADJUSTMENT_REASON_INVALID_FOR_DIRECTION`; `INVENTORY.BATCH_REQUIRED` for batch-tracked products; `INVENTORY.INSUFFICIENT_STOCK` (409) in deny-negative warehouses; a loss may drop on-hand below reserved (plan 17). `INVENTORY.ADJUST` at the **warehouse**.

## Server / client
Pattern *Form* (`ui-ux-patterns.md` §3): server page loads options (id + label only); the form is a client leaf.

## Data flow
Door 3 with an `Idempotency-Key` per intent (required). Invalidates stock reads for that warehouse/product.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Commands shown only when `can(INVENTORY.ADJUST, warehouse)` passes **and** the status allows them; the backend re-checks both.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/inventory/adjustments/new/page.tsx`, form

## Acceptance
- double-click *Save* creates one movement
- out beyond stock in a deny-negative warehouse → clear message

## Tests
Component: reason list filtered by direction; same key on retry.

## Manual check
*Inventory → Adjust stock* → WH-MAIN, product, +100, OPENING_BALANCE, cost 50 → saved. Then −1000 WASTAGE → "Insufficient stock". Throttle to offline after *Save*, back online, *Save* again → one movement only.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
- Mappers: Added `toStockMovementRow`, `REASON_LABELS`, `INCREASE_REASONS`, `DECREASE_REASONS`; unit-tested in `mappers.test.ts`.
- Schemas: Added `adjustmentFormSchema` with direction/reason compatibility refinement, signed decimal quantity handling (`parseDecimal`, `formatDecimal`), unit cost formatting, and backend error mappings (`INVENTORY.BATCH_REQUIRED`, `INVENTORY.ADJUSTMENT_REASON_INVALID_FOR_DIRECTION`, `INVENTORY.INSUFFICIENT_STOCK`); unit-tested in `schemas.test.ts`.
- Mutations: Added `useCreateAdjustment` sending required `Idempotency-Key` and invalidating inventory queries.
- Server loaders: `loadAdjustmentReferences` loading warehouses and active products in parallel.
- UI Component: Built `<AdjustmentForm>` with warehouse select, product select, dynamic batch select (for batch-tracked items), direction toggle (Stock In / Stock Out), filtered reason codes, quantity input with unit label, conditional unit cost input, and date/time selector.
- Route: `src/app/(app)/[org]/inventory/adjustments/new/page.tsx` with `loading.tsx` and `error.tsx`.
- Verification: Component tests in `adjustments.test.tsx`, `pnpm check` (437 tests passing across 74 files), and `pnpm build` passed with zero errors.
