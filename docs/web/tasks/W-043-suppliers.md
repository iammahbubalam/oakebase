# W-043 — Suppliers with addresses and contacts

## Status
BACKLOG

## System
Feature modules

## Objective
The supplier master: list, detail, create, edit, archive, addresses, contacts.

## Context
`supplier` stays a lean vendor master (`CLAUDE.md`).

## Scope
- list (cursor)
- detail
- create/edit
- archive/activate
- addresses and contacts (as W-041)

## Non-goals
- statement (W-059)
- search (Q-B04)

## Depends on
W-027, W-041 (same child-row pattern).

## Backend endpoints
- `GET /api/v1/suppliers?organizationId*&cursor&limit` — List — SUPPLIER.READ (filters) @ org
- `GET /api/v1/suppliers/{id}` — Get one — SUPPLIER.READ @ org
- `POST /api/v1/suppliers` — Create — SUPPLIER.MANAGE @ org
- `PUT /api/v1/suppliers/{id}` — Update — SUPPLIER.MANAGE @ org — `If-Match` required
- `POST /api/v1/suppliers/{id}/archive` — Archive — SUPPLIER.MANAGE @ org
- `POST /api/v1/suppliers/{id}/activate` — Activate — SUPPLIER.MANAGE @ org
- `GET /api/v1/suppliers/{supplierId}/addresses` — List — SUPPLIER.READ @ org
- `POST /api/v1/suppliers/{supplierId}/addresses` — Create — SUPPLIER.MANAGE @ org
- `PUT /api/v1/suppliers/{supplierId}/addresses/{addressId}` — Update — SUPPLIER.MANAGE @ org — `If-Match` required
- `DELETE /api/v1/suppliers/{supplierId}/addresses/{addressId}` — Delete (child row) — SUPPLIER.MANAGE @ org
- `GET /api/v1/suppliers/{supplierId}/contacts` — List — SUPPLIER.READ @ org
- `POST /api/v1/suppliers/{supplierId}/contacts` — Create — SUPPLIER.MANAGE @ org
- `PUT /api/v1/suppliers/{supplierId}/contacts/{contactId}` — Update — SUPPLIER.MANAGE @ org — `If-Match` required
- `DELETE /api/v1/suppliers/{supplierId}/contacts/{contactId}` — Delete (child row) — SUPPLIER.MANAGE @ org

## Business rules
`SUPPLIER.CODE_TAKEN`, `SUPPLIER.BIN_TAKEN`; archived suppliers cannot be used on new purchases (`PURCHASING.SUPPLIER_INACTIVE`).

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
- add `src/app/(app)/[org]/suppliers/**`
- add `src/features/supplier/**`

## Acceptance
- full CRUD-by-commands works
- archived supplier not offered on a new PO

## Tests
Component + mapper.

## Manual check
*Suppliers → New* → add an address and a contact → archive → *New purchase order* no longer offers it.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
Q-B04

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
