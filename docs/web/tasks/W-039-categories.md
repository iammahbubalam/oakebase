# W-039 — Categories

## Status
BACKLOG

## System
Feature modules

## Objective
List, create, edit, archive and activate product categories.

## Context
Second list using the table pattern (W-018 becomes a real pattern).

## Scope
- list (cursor)
- create/edit
- archive/activate

## Non-goals
- category trees (the backend is flat)

## Depends on
W-027.

## Backend endpoints
- `GET /api/v1/categories?organizationId*&cursor&limit` → 200 `CursorPageCategoryView` — CATALOG.CATEGORY_READ (filters) @ organization
- `GET /api/v1/categories/{id}` → 200 `CategoryView` — CATALOG.CATEGORY_READ (filters) @ organization
- `POST /api/v1/categories` → 201 `CategoryView` — CATALOG.CATEGORY_MANAGE @ organization — `Idempotency-Key` optional
- `PUT /api/v1/categories/{id}` → 200 `CategoryView` — CATALOG.CATEGORY_MANAGE @ organization — `If-Match` **required**
- `POST /api/v1/categories/{id}/archive` → 200 `CategoryView` — CATALOG.CATEGORY_MANAGE @ organization
- `POST /api/v1/categories/{id}/activate` → 200 `CategoryView` — CATALOG.CATEGORY_MANAGE @ organization

## Business rules
`CATALOG.CATEGORY_CODE_TAKEN`; archived categories cannot be chosen for products (`PRODUCT.CATEGORY_NOT_FOUND`).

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
- add `src/app/(app)/[org]/catalog/categories/**`

## Acceptance
- archived category disappears from the product form's options

## Tests
Component: list/form.

## Manual check
*Catalog setup → Categories → New* "Dairy" → saved → archive it → *New product* no longer offers it.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
