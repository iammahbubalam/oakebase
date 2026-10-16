# W-028 — Product detail

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Feature modules

## Objective

Show one product with its identifying data, status and the actions the user may take.

## Context

Second half of the list/detail pattern; carries the `version` needed for edits.

## Scope

- route `…/catalog/products/[id]/page.tsx`
- loader `loadProduct(id)` → view shape incl. `version`
- sections: identity (code, name, barcode, brand), classification (category, tax code, base unit), stock settings (batch tracked, shelf life, reorder point), variants (`GET …/variants`)
- actions: _Edit_, _Archive_/_Activate_ per status and permission
- 404 → the shared not-found page

## Non-goals

- editing (W-030)
- conversions (W-032)
- price (W-033)

## Depends on

W-027.

## Backend endpoints

- `GET /api/v1/products/{id}` → 200 `ProductView` — CATALOG.PRODUCT_READ (filters) @ organization
- `GET /api/v1/products/{id}/variants` → 200 `array of ProductView` — CATALOG.PRODUCT_READ (filters) @ organization

## Business rules

Out of scope or missing → 404 with `PRODUCT.NOT_FOUND` either way (rule F5). Product `code` is unique per organization and **cannot be changed** after creation (`UpdateProductRequest` has no `code`); `barcode` unique per organization (`PRODUCT.BARCODE_TAKEN`); variants are one level deep (`PRODUCT.PARENT_HAS_PARENT`, `PRODUCT.ALREADY_HAS_VARIANTS`); a batch-tracked product needs `shelfLifeDays` (`PRODUCT.SHELF_LIFE_REQUIRED`); `baseUomId` must be an active unit (`PRODUCT.UOM_NOT_FOUND`). Products are archived/activated, never deleted (rule A7).

## Server / client

All server; action buttons are client leaves added in W-030/W-031.

## Data flow

Door 1; `version` passed to the edit form later.

## States

loading · error · not found · success · archived banner.

## Security

An id in the URL is untrusted; the backend decides visibility.

## Performance

Two parallel calls.

## Accessibility

Definition-list layout for fields; headings per section.

## Files

- add `src/app/(app)/[org]/catalog/products/[id]/page.tsx`
- add `src/features/catalog/products/loaders.ts` (detail loader), `products/components/product-detail.tsx`

## Acceptance

- unknown id → not-found page
- archived product shows the banner and only _Activate_

## Tests

Unit: mapper. Component: archived vs active actions.

## Manual check

From the list, click a product code → detail. Change one character of the id in the URL → "Not found or not available to you".

## Risks

none

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. `[id]/page.tsx` + `product-detail.tsx`: identity, classification, stock settings, variants
(parent and children linked), attributes (read-only); breadcrumb; archived banner. Loader fetches
product, variants, conversions and reference lists in parallel; a product of another organization is
"not found" (rule F5). List codes link to the detail. Checked live: click MILK-1L → detail; a changed
id → "Not found, or not available to you" inside the shell; archived product → banner, only
_Activate_.
