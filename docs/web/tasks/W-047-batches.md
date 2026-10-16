# W-047 — Batches: list per product, create, block, activate

## Status

REVIEW

## System

Feature modules

## Objective

Manage batches of batch-tracked products (expiry-driven stock).

## Context

Cursor list per product, soonest expiry first, no-expiry last (core plan 18c).

## Scope

- batches section on the product detail (active by default, _show inactive_ toggle)
- create batch (number, manufactured/expiry dates)
- block/activate

## Non-goals

- FEFO picking (deferred)

## Depends on

W-028, W-020.

## Backend endpoints

- `GET /api/v1/inventory/batches?productId*&includeInactive&cursor&limit` → 200 `CursorPageBatchView` — INVENTORY.READ (filters) @ organization
- `GET /api/v1/inventory/batches/{id}` → 200 `BatchView` — INVENTORY.READ (filters) @ organization
- `POST /api/v1/inventory/batches` → 201 `BatchView` — INVENTORY.ADJUST @ organization — `Idempotency-Key` optional
- `POST /api/v1/inventory/batches/{id}/block` → 200 `BatchView` — INVENTORY.ADJUST @ organization
- `POST /api/v1/inventory/batches/{id}/activate` → 200 `BatchView` — INVENTORY.ADJUST @ organization

## Business rules

Statuses ACTIVE/EXPIRED/BLOCKED; `INVENTORY.BATCH_NO_TAKEN` (per product); expiry ≥ manufacture date; stock in EXPIRED/BLOCKED batches can still be written off but not transferred or sold (plan 17).

## Server / client

Pattern _List_ (`ui-ux-patterns.md` §1): server page + rows; client load-more footer and any filter control.

## Data flow

Door 1 for reads (hydrated where interactive); door 3 for writes via W-013 — master-data `PUT` sends `If-Match: "<version>"`; creates send an optional `Idempotency-Key` per intent (accepted since core plan 19e), so a retried create replays instead of failing with `…CODE_TAKEN`. Invalidate the feature's list and detail keys; `router.refresh()` for server-rendered parts.

## States

loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security

Organization id from the resolved route, never a form field; buttons hidden by `can()`, the backend decides.

## Performance

Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility

Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files

- add `src/features/inventory/**` (batches)

## Acceptance

- expired batch shows EXPIRED badge; _show inactive_ reveals it

## Tests

Component; mapper.

## Manual check

Batch-tracked product → _Batches → New_ `B-001` expiring next month → listed → _Block_ → hidden until _show inactive_.

## Risks

Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

- Mappers: Added `toBatchRow`, `BATCH_STATUS` (`ACTIVE`, `EXPIRED`, `BLOCKED`) with tone mapping; unit-tested in `mappers.test.ts`.
- Schemas: Added `batchFormSchema` with date comparison refinement (expiry >= manufacture date) and `INVENTORY.BATCH_NO_TAKEN` error mapping; unit-tested in `schemas.test.ts`.
- Cache keys & mutations: `batchesKeys.list`, `useCreateBatch` with idempotency key, `useSetBatchStatus` (block/activate).
- Queries & Loaders: `fetchBatchesPage` with `includeInactive` cursor pagination; `loadBatchesScreen` server prefetch loader.
- Policies: `canReadInventory`, `canAdjustInventory`.
- UI Components:
  - `<BatchForm>`: create batch modal form with batch number, manufacture date, and expiry date.
  - `<AddBatchButton>` & `<ToggleBatchStatusButton>`: interactive actions with Block confirmation dialog (`ConfirmDialog`) and Activate action.
  - `<BatchesList>`: cursor list with "Show inactive & blocked" toggle and `<LoadMoreFooter>`.
  - `<ProductBatches>`: server card with hydration boundary.
- Integration: Rendered `<ProductBatches>` in `ProductDetail` (`src/app/(app)/[org]/catalog/products/[id]/page.tsx`) when `product.batchTracked && canReadInventory`.
- Verification: Component tests in `batches.test.tsx`, `pnpm check` (427 tests passing across 71 files), and `pnpm build` passed with zero errors.
