# W-037 — Warehouses

## Status
BACKLOG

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
- `GET /api/v1/organizations/{organizationId}/warehouses` — List for an organization — ORGANIZATION.WAREHOUSE_READ (filters) @ warehouse
- `GET /api/v1/warehouses/{id}` — Get one — ORGANIZATION.WAREHOUSE_READ @ warehouse
- `POST /api/v1/warehouses` — Create — ORGANIZATION.WAREHOUSE_MANAGE @ org
- `PUT /api/v1/warehouses/{id}` — Update — ORGANIZATION.WAREHOUSE_MANAGE @ warehouse — `If-Match` required
- `POST /api/v1/warehouses/{id}/archive` — Archive — ORGANIZATION.WAREHOUSE_MANAGE @ warehouse
- `POST /api/v1/warehouses/{id}/activate` — Activate — ORGANIZATION.WAREHOUSE_MANAGE @ warehouse

## Business rules
Types: MAIN, RETAIL, TRANSIT, QUARANTINE, COLLECTION_POINT, PRODUCTION, PACKAGING, COLD_STORAGE. Warehouses belong to the organization, not a branch. `WAREHOUSE.CODE_TAKEN`. Reads filtered per warehouse scope.

## Server / client
Pattern *List* (`ui-ux-patterns.md` §1): server page + rows; client load-more footer and any filter control.

## Data flow
Door 1 for reads (hydrated where interactive); door 3 for writes via W-013 — master-data `PUT` sends `If-Match: "<version>"`; creates take no `Idempotency-Key` (G-3). Invalidate the feature's list and detail keys; `router.refresh()` for server-rendered parts.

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
—
