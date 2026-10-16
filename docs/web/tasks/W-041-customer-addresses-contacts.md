# W-041 — Customer addresses and contacts

## Status

REVIEW

## System

Feature modules

## Objective

Manage a customer's addresses and contacts on the customer page.

## Context

Child rows; the backend offers hard delete for these (the backend offers hard delete only for child rows).

## Scope

- addresses: list, add, edit (`If-Match`), delete (confirm)
- contacts: list, add, edit, delete

## Non-goals

- maps/geocoding

## Depends on

W-040, W-022.

## Backend endpoints

- `GET /api/v1/customers/{customerId}/addresses` → 200 `array of CustomerAddressView` — CUSTOMER.READ (filters) @ organization
- `POST /api/v1/customers/{customerId}/addresses` → 201 `CustomerAddressView` — CUSTOMER.MANAGE @ organization — `Idempotency-Key` optional
- `PUT /api/v1/customers/{customerId}/addresses/{addressId}` → 200 `CustomerAddressView` — CUSTOMER.MANAGE @ organization — `If-Match` **required**
- `DELETE /api/v1/customers/{customerId}/addresses/{addressId}` → 204 `—` — CUSTOMER.MANAGE @ organization
- `GET /api/v1/customers/{customerId}/contacts` → 200 `array of CustomerContactView` — CUSTOMER.READ (filters) @ organization
- `POST /api/v1/customers/{customerId}/contacts` → 201 `CustomerContactView` — CUSTOMER.MANAGE @ organization — `Idempotency-Key` optional
- `PUT /api/v1/customers/{customerId}/contacts/{contactId}` → 200 `CustomerContactView` — CUSTOMER.MANAGE @ organization — `If-Match` **required**
- `DELETE /api/v1/customers/{customerId}/contacts/{contactId}` → 204 `—` — CUSTOMER.MANAGE @ organization

## Business rules

Permission follows the parent customer (`CUSTOMER.READ`/`MANAGE`); address types from the shared `AddressType`.

## Server / client

Pattern _Detail_ (`ui-ux-patterns.md` §2): server page; action buttons are client leaves.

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

- add `src/features/customer/customers/components/{addresses,contacts}*`

## Acceptance

- add/edit/delete each works; stale edit → 412

## Tests

Component: forms.

## Manual check

Customer page → _Addresses → Add_ → saved → _Edit_ → saved → _Delete_ → confirm → gone. Same for contacts.

## Risks

Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

- Mappers: `customerAddressMapper` and `customerContactMapper` mapped from API DTOs to view models; unit-tested in `mappers.test.ts`.
- Schemas: `customerAddressSchema` and `customerContactSchema` with Zod validation for address fields, address types, and contact details (name, email, phone, role, primary flag); unit-tested in `schemas.test.ts`.
- Mutations: `useCreateCustomerAddress`, `useUpdateCustomerAddress` (`If-Match` optimistic locking), `useDeleteCustomerAddress`, `useCreateCustomerContact`, `useUpdateCustomerContact` (`If-Match`), and `useDeleteCustomerContact` using mutation helpers and key invalidations.
- Loaders: `loadCustomerAddresses` and `loadCustomerContacts` added to server loaders.
- Components:
  - Address list (`CustomerAddresses`) and contact list (`CustomerContacts`) with add/edit/delete triggers.
  - Dialog forms (`AddressFormModal`, `ContactFormModal`) handling create and edit flows with backend field error mapping.
  - Action menus / delete confirmation (`AddressActionsClient`, `ContactActionsClient`) using `ConfirmDialog`.
- Integration: Integrated addresses and contacts sections into customer detail page (`[id]/page.tsx` and `CustomerDetail`).
- Tests: Added comprehensive component tests in `addresses-contacts.test.tsx` verifying address/contact creation, editing, optimistic locking headers, and deletion.
- Suite: `pnpm check` (307 tests passing) and `pnpm build` pass cleanly.
