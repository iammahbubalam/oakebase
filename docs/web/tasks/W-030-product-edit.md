# W-030 — Edit product with optimistic locking (If-Match / 412)

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Feature modules

## Objective

Edit safely: send the version the user saw, and never overwrite someone else's change silently.

## Context

Rule E2. `PUT /products/{id}` requires `If-Match` (428 without it) and replaces every editable field.

## Scope

- edit form reusing `product-form.client.tsx` (code read-only)
- `useUpdateProduct(id)` sends `If-Match: "<version>"`
- **send every editable field** — the `PUT` replaces the product, so an omitted field is cleared
- 412 → keep the input, banner "changed by someone else" with _Reload_ (shows latest; user re-applies)
- invalidate detail + list

## Non-goals

- merging concurrent edits

## Depends on

W-029.

## Backend endpoints

- `PUT /api/v1/products/{id}` → 200 `ProductView` — CATALOG.PRODUCT_MANAGE @ organization — `If-Match` **required**

## Business rules

Product `code` is unique per organization and **cannot be changed** after creation (`UpdateProductRequest` has no `code`); `barcode` unique per organization (`PRODUCT.BARCODE_TAKEN`); variants are one level deep (`PRODUCT.PARENT_HAS_PARENT`, `PRODUCT.ALREADY_HAS_VARIANTS`); a batch-tracked product needs `shelfLifeDays` (`PRODUCT.SHELF_LIFE_REQUIRED`); `baseUomId` must be an active unit (`PRODUCT.UOM_NOT_FOUND`). Products are archived/activated, never deleted (rule A7). Stale `If-Match` → 412 `COMMON.VERSION_CONFLICT`; missing → 428 `COMMON.PRECONDITION_REQUIRED`.

## Server / client

Server page loads the product (incl. `version`); client form.

## Data flow

Door 3 with `If-Match`.

## States

editing · submitting · field errors · stale (412) · success.

## Security

n/a beyond the backend's checks.

## Performance

n/a.

## Accessibility

The stale banner is `role="alert"` and keeps focus in the form.

## Files

- add `src/app/(app)/[org]/catalog/products/[id]/edit/page.tsx`
- change `src/features/catalog/products/mutations.ts`

## Acceptance

- two tabs editing the same product: the second save gets the stale banner, input kept
- no field is silently cleared by saving

## Tests

Component: 412 keeps values and shows the banner; payload contains every editable field.

## Manual check

Open the same product's _Edit_ in two tabs. Tab A: change the name → _Save_ → saved. Tab B: change the brand → _Save_ → "This record was changed by someone else" and your brand is still in the field → _Reload_ → the name from tab A is shown.

## Risks

Forgetting a field in the payload clears data — the component test asserts the full field set.

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. `[id]/edit/page.tsx` reuses the form (code shown, not editable). `useUpdateProduct` sends
`If-Match: "<version>"` and **every editable field** (the request type makes a forgotten field a compile
error; `parentProductId`/`attributes` carried over). 412 → warning banner scrolled into view, input kept,
_Reload_. Archived products redirect to their page (edits are refused while archived). Checked live
with two tabs: A saves the name; B's save → banner, B's brand still in the field; _Reload_ shows A's
name; shelf life, category and country survived the edit.
