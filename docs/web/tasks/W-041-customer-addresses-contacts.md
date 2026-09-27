# W-041 — Customer addresses and contacts

## Status
BACKLOG

## System
Feature modules

## Objective
Manage a customer's addresses and contacts on the customer page.

## Context
Child rows; the backend offers hard delete for these (G-11).

## Scope
- addresses: list, add, edit (`If-Match`), delete (confirm)
- contacts: list, add, edit, delete

## Non-goals
- maps/geocoding

## Depends on
W-040, W-022.

## Backend endpoints
- `GET /api/v1/customers/{customerId}/addresses` — List — CUSTOMER.READ @ org
- `POST /api/v1/customers/{customerId}/addresses` — Create — CUSTOMER.MANAGE @ org
- `PUT /api/v1/customers/{customerId}/addresses/{addressId}` — Update — CUSTOMER.MANAGE @ org — `If-Match` required
- `DELETE /api/v1/customers/{customerId}/addresses/{addressId}` — Delete (child row) — CUSTOMER.MANAGE @ org
- `GET /api/v1/customers/{customerId}/contacts` — List — CUSTOMER.READ @ org
- `POST /api/v1/customers/{customerId}/contacts` — Create — CUSTOMER.MANAGE @ org
- `PUT /api/v1/customers/{customerId}/contacts/{contactId}` — Update — CUSTOMER.MANAGE @ org — `If-Match` required
- `DELETE /api/v1/customers/{customerId}/contacts/{contactId}` — Delete (child row) — CUSTOMER.MANAGE @ org

## Business rules
Permission follows the parent customer (`CUSTOMER.READ`/`MANAGE`); address types from the shared `AddressType`.

## Server / client
Pattern *Detail* (`ui-ux-patterns.md` §2): server page; action buttons are client leaves.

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
- add `src/features/customer/components/{addresses,contacts}*`

## Acceptance
- add/edit/delete each works; stale edit → 412

## Tests
Component: forms.

## Manual check
Customer page → *Addresses → Add* → saved → *Edit* → saved → *Delete* → confirm → gone. Same for contacts.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
