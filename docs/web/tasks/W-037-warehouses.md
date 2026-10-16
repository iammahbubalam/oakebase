# W-037 — Warehouses

> **OBSOLETE — The Warehouses screen was removed in G3 slice 1; its replacement is Locations plus Stock rules (`features/inventory/settings`, G3 slices 2–3).**
>
> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW — built and checked; waiting for the owner's hand check

## System
Feature modules

## Objective
List, create, edit, archive and activate warehouses, including the negative-stock setting.

## Context
Stock, sales and purchasing are checked at warehouse scope.

## Scope
- list, detail/edit, create, archive/activate
- type select
- `allowNegativeStock` with an explanation of what it permits

## Non-goals
- stock views (W-047 onwards)

## Depends on
W-035.

## Backend endpoints
- `GET /api/v1/organizations/{organizationId}/warehouses` → 200 `array of WarehouseView` — ORGANIZATION.WAREHOUSE_READ (filters) @ organization or warehouse
- `GET /api/v1/warehouses/{id}` → 200 `WarehouseView` — ORGANIZATION.WAREHOUSE_READ (filters) @ warehouse
- `POST /api/v1/warehouses` → 201 `WarehouseView` — ORGANIZATION.WAREHOUSE_MANAGE @ organization — `Idempotency-Key` optional
- `PUT /api/v1/warehouses/{id}` → 200 `WarehouseView` — ORGANIZATION.WAREHOUSE_MANAGE @ warehouse — `If-Match` **required**
- `POST /api/v1/warehouses/{id}/archive` → 200 `WarehouseView` — ORGANIZATION.WAREHOUSE_MANAGE @ warehouse
- `POST /api/v1/warehouses/{id}/activate` → 200 `WarehouseView` — ORGANIZATION.WAREHOUSE_MANAGE @ warehouse

## Business rules
Types: MAIN, RETAIL, TRANSIT, QUARANTINE, COLLECTION_POINT, PRODUCTION, PACKAGING, COLD_STORAGE. Warehouses belong to the organization, not a branch. `WAREHOUSE.CODE_TAKEN`. Reads filtered per warehouse scope.

## Server / client
Pattern *List* (`ui-ux-patterns.md` §1): server page + rows; client load-more footer and any filter control.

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
- add `src/app/(app)/[org]/organization/warehouses/**`

## Acceptance
- negative-stock toggle saved and shown
- archive → cannot be chosen on new documents

## Tests
Component: form; mapper.

## Manual check
*Warehouses → New* → `WH-MAIN`, type MAIN, negative stock off → saved → edit → toggle on → saved.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
2026-10-04. `features/organization/warehouses/**`, route `/[org]/organization/warehouses`: list, create /
edit (name, type, allow negative stock) in a dialog, archive/activate. Types named in business words
(`WAREHOUSE_TYPES satisfies Record<WarehouseType, …>` — a new backend type is a type error). Turning
negative stock on shows what it permits and a warning. Per-row manage rights as for branches.
Checked by `e2e/organization.spec.ts`: create WH-MAIN (Cold storage), then allow negative stock.
