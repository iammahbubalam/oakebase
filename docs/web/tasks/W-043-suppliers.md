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
- list (cursor) with a search box (`?q=` in the URL, core plan 19c)
- detail
- create/edit
- archive/activate
- addresses and contacts (as W-041)

## Non-goals
- statement (W-059)

## Depends on
W-027, W-041 (same child-row pattern).

## Backend endpoints
- `GET /api/v1/suppliers?organizationId*&q&cursor&limit` → 200 `CursorPageSupplierView` — SUPPLIER.READ (filters) @ organization
- `GET /api/v1/suppliers/{id}` → 200 `SupplierView` — SUPPLIER.READ (filters) @ organization
- `POST /api/v1/suppliers` → 201 `SupplierView` — SUPPLIER.MANAGE @ organization — `Idempotency-Key` optional
- `PUT /api/v1/suppliers/{id}` → 200 `SupplierView` — SUPPLIER.MANAGE @ organization — `If-Match` **required**
- `POST /api/v1/suppliers/{id}/archive` → 200 `SupplierView` — SUPPLIER.MANAGE @ organization
- `POST /api/v1/suppliers/{id}/activate` → 200 `SupplierView` — SUPPLIER.MANAGE @ organization
- `GET /api/v1/suppliers/{supplierId}/addresses` → 200 `array of SupplierAddressView` — SUPPLIER.READ (filters) @ organization
- `POST /api/v1/suppliers/{supplierId}/addresses` → 201 `SupplierAddressView` — SUPPLIER.MANAGE @ organization — `Idempotency-Key` optional
- `PUT /api/v1/suppliers/{supplierId}/addresses/{addressId}` → 200 `SupplierAddressView` — SUPPLIER.MANAGE @ organization — `If-Match` **required**
- `DELETE /api/v1/suppliers/{supplierId}/addresses/{addressId}` → 204 `—` — SUPPLIER.MANAGE @ organization
- `GET /api/v1/suppliers/{supplierId}/contacts` → 200 `array of SupplierContactView` — SUPPLIER.READ (filters) @ organization
- `POST /api/v1/suppliers/{supplierId}/contacts` → 201 `SupplierContactView` — SUPPLIER.MANAGE @ organization — `Idempotency-Key` optional
- `PUT /api/v1/suppliers/{supplierId}/contacts/{contactId}` → 200 `SupplierContactView` — SUPPLIER.MANAGE @ organization — `If-Match` **required**
- `DELETE /api/v1/suppliers/{supplierId}/contacts/{contactId}` → 204 `—` — SUPPLIER.MANAGE @ organization

## Business rules
`SUPPLIER.CODE_TAKEN`, `SUPPLIER.BIN_TAKEN`; archived suppliers cannot be used on new purchases (`PURCHASING.SUPPLIER_INACTIVE`).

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
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
