# W-033 — Product selling price

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Feature modules

## Objective

Show and set the organization's current selling price for a product.

## Context

`CATALOG.PRICE_READ`/`PRICE_MANAGE`; customer-specific prices are a sales feature (W-067).

## Scope

- price section on the detail page
- `PRODUCT.PRICE_NOT_FOUND` (404) → "No price set" (not an error state)
- set price form with `If-Match` when a price exists

## Non-goals

- price history (backend keeps only the current price)
- customer prices

## Depends on

W-028, W-020 (money format).

## Backend endpoints

- `GET /api/v1/products/{productId}/price?organizationId*` → 200 `PriceView` — CATALOG.PRICE_READ @ organization
- `PUT /api/v1/products/{productId}/price` → 200 `PriceView` — CATALOG.PRICE_MANAGE @ organization — `If-Match` optional

## Business rules

Money is `NUMERIC(19,4)`; displayed from the backend value, never computed (rule H7).

## Server / client

Server display; client form.

## Data flow

Door 1 / door 3 with `If-Match: "<price.version>"`.

## States

no price · price · editing · stale (412).

## Security

Section hidden without `CATALOG.PRICE_READ`.

## Performance

n/a.

## Accessibility

Currency announced with the amount.

## Files

- add `src/features/catalog/products/components/product-price.tsx`, `set-price-form.client.tsx`

## Acceptance

- no price → "No price set" + _Set price_ if allowed
- set → shown formatted

## Tests

Component: 404 renders the empty case.

## Manual check

Product without price → "No price set" → _Set price_ `75.50` → shows `৳75.50` (format per Q-11).

## Risks

The PUT's `If-Match` for a first price — verify against the backend when starting (the spec marks it optional).

## Open questions

Q-11 → decided, ADR-018

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. `product-price.tsx` + `set-price-form.client.tsx`; section only with `CATALOG.PRICE_READ`,
form only with `PRICE_MANAGE`. `PRODUCT.PRICE_NOT_FOUND` → "No price set." (not an error). A change
sends `If-Match` with the price's version; 412 → "changed meanwhile" + _Show the latest_. Amount shown
with the organization's base currency (`৳75.50`, read aloud "75.50 BDT"). Checked live on TEST-03:
no price → set 75.50 → `৳75.50` → change to 1234567.5 → `৳12,34,567.50`; "12,5" → field message.
