# W-040 — Customers: list, detail, create, edit, archive, pipeline stage

## Status

REVIEW

## System

Feature modules

## Objective

The customer master with its sales pipeline stages.

## Context

`customer` is the buyer side and the base of a future CRM (`CLAUDE.md` module map).

## Scope

- list (cursor) with a search box (`?q=` in the URL, core plan 19c) with stage filter in the URL
- detail
- create/edit (`If-Match`)
- archive/activate
- stage commands: qualify (LEAD→PROSPECT), convert (PROSPECT→CUSTOMER), deactivate (→INACTIVE), reactivate (INACTIVE→CUSTOMER)
- phone lookup box (`/customers/lookup`) for the counter

## Non-goals

- statement (W-069)
- prices (W-067)

## Depends on

W-027, W-015.

## Backend endpoints

- `GET /api/v1/customers?organizationId*&stage&q&cursor&limit` → 200 `CursorPageCustomerView` — CUSTOMER.READ (filters) @ organization
- `GET /api/v1/customers/lookup?organizationId*&phone*` → 200 `CustomerView` — CUSTOMER.READ (filters) @ organization
- `GET /api/v1/customers/{id}` → 200 `CustomerView` — CUSTOMER.READ (filters) @ organization
- `POST /api/v1/customers` → 201 `CustomerView` — CUSTOMER.MANAGE @ organization — `Idempotency-Key` optional
- `PUT /api/v1/customers/{id}` → 200 `CustomerView` — CUSTOMER.MANAGE @ organization — `If-Match` **required**
- `POST /api/v1/customers/{id}/archive` → 200 `CustomerView` — CUSTOMER.MANAGE @ organization
- `POST /api/v1/customers/{id}/activate` → 200 `CustomerView` — CUSTOMER.MANAGE @ organization
- `POST /api/v1/customers/{id}/qualify` → 200 `CustomerView` — CUSTOMER.MANAGE @ organization
- `POST /api/v1/customers/{id}/convert` → 200 `CustomerView` — CUSTOMER.MANAGE @ organization
- `POST /api/v1/customers/{id}/deactivate` → 200 `CustomerView` — CUSTOMER.MANAGE @ organization
- `POST /api/v1/customers/{id}/reactivate` → 200 `CustomerView` — CUSTOMER.MANAGE @ organization

## Business rules

Stages LEAD/PROSPECT/CUSTOMER/INACTIVE; illegal transitions → `CUSTOMER.INVALID_STAGE_TRANSITION`. Unique per organization: code, BIN, external reference, phone (`CUSTOMER.*_TAKEN`); phone normalised (`CUSTOMER.PHONE_INVALID`). `creditLimit` is money (enforced at sales-order confirm, `SALES.CREDIT_LIMIT_EXCEEDED`). Price categories BULK/RETAIL/KHUCHRA.

## Server / client

Pattern _List_ (`ui-ux-patterns.md` §1): server page + rows; client load-more footer and any filter control.

## Data flow

Door 1 for reads (hydrated where interactive); door 3 for writes via W-013 — master-data `PUT` sends `If-Match: "<version>"`; creates send an optional `Idempotency-Key` per intent (accepted since core plan 19e), so a retried create replays instead of failing with `…CODE_TAKEN`. Invalidate the feature's list and detail keys; `router.refresh()` for server-rendered parts. Stage filter is a URL param (W-015).

## States

loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security

Organization id from the resolved route, never a form field; buttons hidden by `can()`, the backend decides.

## Performance

Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility

Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files

- add `src/app/(app)/[org]/customers/**`
- add `src/features/customer/**`

## Acceptance

- stage buttons shown only for legal transitions
- phone lookup finds a customer however the number is spaced
- stage filter survives refresh

## Tests

Unit: stage → allowed commands (pure, mirrors the backend's transitions); component: form errors.

## Manual check

_Customers → New_ (stage LEAD) → _Qualify_ → PROSPECT → _Convert_ → CUSTOMER. Filter _Lead_ → URL `?stage=LEAD` → refresh → still filtered. Lookup `01711-000 000` → finds a customer saved as `01711000000`.

## Risks

Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-10-05. `features/customer/customers/**`, routes `/[org]/customers`, `/customers/new`,
`/customers/[id]`, `/customers/[id]/edit` (big-record pattern: list → detail → edit pages).

- **List:** cursor list, search (`?q=`) and stage tabs (`?stage=`) as plain server links — Back and
  refresh keep the filter. The counter's phone lookup is a box on the list (not a separate
  `/customers/lookup` page): it normalises the number like the backend (`phone.ts`) and opens the
  customer, or says "No customer with …".
- **Detail:** identity, commercial terms (credit limit as money in the organization's currency,
  "No limit" when empty; payment terms, 0 = cash on delivery), pipeline (conversion date in the
  organization's timezone), notes. Stage buttons only for legal moves (`stageCommands`, a pure mirror
  of the backend table, unit-tested); if another tab moved the stage first, the backend's
  `CUSTOMER.INVALID_STAGE_TRANSITION` refreshes the page and says so. Archive/activate via
  `LifecycleButton`; an archived customer has no Edit and its edit URL redirects to the detail.
- **Form:** one form for create and edit (`useSubmitForm`); stage chosen only at creation (Lead or
  Customer); every editable field sent on `PUT` (`EveryField`), `assignedTo` carried over; taken
  code/BIN/phone/external reference land on their field with the catalog's wording.
- New shared patterns (second real use): `SearchBox` (products, customers), `DetailSection` /
  `DetailField` (product, company, customer).
- Shell fix found while checking at phone width: the organization switcher pushed the top bar to
  538 px on a 390 px screen on **every** page; it now shrinks and truncates.
- Checked by `e2e/customers.spec.ts` (5 tests): lead → Qualify → Convert; stage filter survives a
  refresh; lookup with spaces, and a miss; taken code refused with input kept; edit terms, archive,
  activate.
