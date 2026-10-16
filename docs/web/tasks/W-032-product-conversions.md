# W-032 — Product unit conversions

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Feature modules

## Objective

List, add and remove a product's unit-of-measure conversions (e.g. 1 crate = 24 pieces).

## Context

Sales and purchasing lines can be entered in any unit that has a conversion (`PRODUCT.CONVERSION_NOT_DEFINED` otherwise).

## Scope

- section on the product detail: list of conversions (from unit, to unit, factor)
- add form (two unit selects + factor)
- delete with confirmation (child row — hard delete is what the backend offers)

## Non-goals

- editing a conversion (the backend has no update — delete and re-add)

## Depends on

W-028, W-022.

## Backend endpoints

- `GET /api/v1/products/{productId}/conversions` → 200 `array of UomConversionView` — CATALOG.PRODUCT_READ (filters) @ organization
- `POST /api/v1/products/{productId}/conversions` → 201 `UomConversionView` — CATALOG.PRODUCT_MANAGE @ organization — `Idempotency-Key` optional
- `DELETE /api/v1/products/{productId}/conversions/{conversionId}` → 204 `—` — CATALOG.PRODUCT_MANAGE @ organization

## Business rules

`PRODUCT.CONVERSION_EXISTS` (one per unit pair), `PRODUCT.CONVERSION_SAME_UNIT`, `PRODUCT.CONVERSION_FACTOR_NOT_POSITIVE`.

## Server / client

List server; add form and delete button client.

## Data flow

Door 1 for the list; door 3 for writes; invalidate the product's conversions key.

## States

empty ("Only the base unit") · list · adding · errors.

## Security

Manage actions only with `CATALOG.PRODUCT_MANAGE`.

## Performance

n/a.

## Accessibility

Factor input with unit labels on both sides.

## Files

- add `src/features/catalog/products/components/product-conversions.tsx`, `add-conversion-form.client.tsx`

## Acceptance

- same unit twice → error; duplicate pair → error; delete removes the row

## Tests

Component: error mapping.

## Manual check

Product detail → _Conversions_ → add _CRATE → PCS, 24_ → row appears. Add it again → "already has a conversion between these two units". Delete → confirm → row gone.

## Risks

none

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. `product-conversions.tsx` (server list, "1 CRATE = 24 PCS" — direction verified in
`UomService.convert`), `add-conversion-form.client.tsx`, `delete-conversion-button.client.tsx` (confirm
dialog). Errors: same unit / factor ≤ 0 caught before sending; `CONVERSION_EXISTS` shown in the form.
Checked live on WATER-2: add CRATE → PCS × 24 → row; add again → "already has a conversion between
these two units"; same unit + 0 → both field errors; delete → "Only the base unit".
