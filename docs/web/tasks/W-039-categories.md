# W-039 — Categories

## Status

REVIEW — built and checked; waiting for the owner's hand check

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

- add `src/app/(app)/[org]/catalog/categories/**`

## Acceptance

- archived category disappears from the product form's options

## Tests

Component: list/form.

## Manual check

_Catalog setup → Categories → New_ "Dairy" → saved → archive it → _New product_ no longer offers it.

## Risks

Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-29. `features/catalog/categories/**` (generated with `pnpm new:object`), route
`/[org]/catalog/categories`. Pattern for small master data (decided here): **one list page, create and
edit in a dialog, archive/activate as row actions** — new shared patterns
`components/patterns/form-dialog.client.tsx` (the form mounts per opening, so each opening is a new
intent with a fresh Idempotency-Key) and `lifecycle-button.client.tsx` (confirm, pending, 409
ALREADY_* → refresh + toast; Products now use it too — second real use, rule B7). The code rule moved
to `domain/code.ts`, shared by product and category forms. `CATALOG.CATEGORY_CODE_TAKEN` lands under
_Code_; edits send `If-Match`; a 412 keeps the text and offers "Close and show the latest". The
_Catalog setup_ menu entry is now a hub (`/[org]/catalog`) linking categories, units and tax codes,
filtered by permission. With this second list, the load-more footer (W-018) is a proven pattern.
Checked by `e2e/catalog-setup.spec.ts` in a fresh organization: create, taken code refused on the
field, rename, archive → no longer offered in the product form, activate.
