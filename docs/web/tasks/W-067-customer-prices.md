# W-067 — Customer prices

## Status

REVIEW

## System

Feature modules

## Objective

Set a customer's own price for a product from a date, see the history, and get suggestions for sales lines.

## Context

Customer-specific pricing (plan 16).

## Scope

- price history per customer
- set price (product, unit, price, from)
- suggestion helper used by W-062/W-066

## Non-goals

- price lists per category (backend has price categories on the customer only)

## Depends on

W-040, W-027.

## Backend endpoints

- `GET /api/v1/customer-prices?organizationId*&customerId*` → 200 `array of CustomerPriceResponse` — SALES.READ (filters) @ organization
- `POST /api/v1/customer-prices` → 201 `CustomerPriceResponse` — SALES.MANAGE_PRICES @ organization — `Idempotency-Key` **required**
- `GET /api/v1/sales-prices/suggest?organizationId*&customerId*&productId*&uomId*` → 200 `PriceSuggestionResponse` — SALES.READ (filters) @ organization

## Business rules

`SALES.CUSTOMER_PRICE_EXISTS`; `SALES.MANAGE_PRICES`; idempotent write (key required).

## Server / client

Pattern _Form_ (`ui-ux-patterns.md` §3): server page loads options (id + label only); the form is a client leaf.

## Data flow

Door 1 for the document; door 3 for commands via W-013 with an `Idempotency-Key` per intent (required, 428 without). Documents take no `If-Match`: a stale command comes back as a business 409 → reload the document and show the message. Invalidate the customer's price history and suggestions.

## States

loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security

Organization id from the resolved route, never a form field; buttons hidden by `can()`, the backend decides.

## Performance

Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility

Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files

- add `src/features/sales/customer-prices/components/*`

## Acceptance

- new price appears in history; suggestion returns it for that customer

## Tests

Component.

## Manual check

Customer → _Prices → Set_ Milk 1L 72 from today → history shows it → new order for that customer suggests 72.

## Risks

Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

—

## Completion notes (plan F3, 2026-10-11)

Customer prices at `/customers/{id}/prices`: the whole history by product (Current / Scheduled / Superseded), and a form to set a price from a moment (type-ahead product, price per base unit, start in the organization's clock). A price for the same product from the same moment is refused with the reason; to correct a price set a later one. Needs `SALES.MANAGE_PRICES` to set, `SALES.READ` to view.
