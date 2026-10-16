# W-027 — Products list (reference feature, part 1)

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Feature modules

## Objective

The first real screen: the organization's products, first page rendered on the server, more on request, with every async state — the pattern every other list copies.

## Context

Reference feature (MASTER_PROMPT §7). Proves W-007, W-010–W-014, W-018–W-021 end to end.

## Scope

- route `app/(app)/[org]/catalog/products/page.tsx`
- `features/catalog/products/loaders.ts` loader + mapper to the columns shown: code, name, base unit, category, status
- **search box** (`?q=` in the URL, code prefix or name contains — core plan 19c)
- `features/catalog/products/keys.ts` `productsKeys` and `products/queries.ts` list options (the key includes `q`)
- table (server rows) + load-more footer (client)
- unit and category names from their own lists (units global, categories per organization) — not per row
- _New product_ button when `can(CATALOG.PRODUCT_MANAGE, org)`
- empty state with the _New product_ action

## Non-goals

- product detail (W-028)

## Depends on

W-012, W-014, W-018, W-019, W-021, W-023.

## Backend endpoints

- `GET /api/v1/products?organizationId*&q&cursor&limit` → 200 `CursorPageProductView` — CATALOG.PRODUCT_READ (filters) @ organization
- `GET /api/v1/uoms?cursor&limit` → 200 `CursorPageUomView` — CATALOG.UOM_READ, super admin (global)
- `GET /api/v1/categories?organizationId*&cursor&limit` → 200 `CursorPageCategoryView` — CATALOG.CATEGORY_READ (filters) @ organization

## Business rules

Lists out of scope return an empty page, not 403. No total count. Product `code` is unique per organization and **cannot be changed** after creation (`UpdateProductRequest` has no `code`); `barcode` unique per organization (`PRODUCT.BARCODE_TAKEN`); variants are one level deep (`PRODUCT.PARENT_HAS_PARENT`, `PRODUCT.ALREADY_HAS_VARIANTS`); a batch-tracked product needs `shelfLifeDays` (`PRODUCT.SHELF_LIFE_REQUIRED`); `baseUomId` must be an active unit (`PRODUCT.UOM_NOT_FOUND`). Products are archived/activated, never deleted (rule A7).

## Server / client

Page, loader, table rows: server. Load-more footer: client (`*.client.tsx`, reason: pagination state).

## Data flow

Door 1: loader prefetches page 1 into `productKeys.list(orgId)`; UoMs (`["global","uoms"]`) and categories (`productKeys`-style org key) loaded in parallel. Door 2: _Load more_. Staleness 30 s; invalidated by any product mutation.

## States

loading (module skeleton) · empty ("No products yet" + _New product_ if allowed) · error (describe + correlation id + retry) · success · refreshing (after a mutation) · no-permission (menu hidden; direct URL → empty list, which the page words as "No products you can see").

## Security

Only the columns shown cross to the client; the full `ProductView` stays on the server.

## Performance

≤ 250 KiB JS (budget); 3 backend calls in parallel on first load; none on the client until _Load more_.

## Accessibility

Table with header cells; code column links to the detail; _Load more_ announces how many rows were added.

## Files

- start with `pnpm new:object catalog/products --view ProductView` (routes, `keys.ts`, `mappers.ts` + test, page component)
- add `src/features/catalog/server.ts`, `products/{loaders,queries}.ts`, `products/components/product-table.tsx`
- change `src/features/catalog/manifest.ts` (`ready: true` on `/catalog/products`)

## Acceptance

- first view shows up to 50 products with no client request for them
- _Load more_ appends the next 50; the button disappears at the end
- an archived product shows an _Archived_ badge
- a user without `CATALOG.PRODUCT_MANAGE` sees no _New product_

## Tests

Unit: mapper, `productKeys`. Component: table states. E2E in W-034.

## Manual check

Open http://localhost:3000/demo/catalog/products (demo company: 20 products) → rows render with no `/api/backend/…/products` request in DevTools → type `milk` in search → URL shows `?q=milk`, only matching rows → refresh → still filtered. With more than 50 products, _Load more_ appends the next page with exactly one request.

## Risks

none

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. Built with `pnpm new:object catalog/products --view ProductView` (its first real use), then
`loaders.ts` (page 1 + unit/category names in parallel; a user who may not read units or categories
gets dashes), `queries.ts` (browser pages mapped identically), `schemas.ts` (`?q=`), `policies.ts`
(`canManageProducts`), `components/{products-page,products-table.client,products-search.client}.tsx`,
`catalog/server.ts`. Only `ProductRow` columns reach the browser. W-014's server prefetch now uses
`fetchInfiniteQuery`, which throws — `prefetchInfiniteQuery` swallowed errors and would have shown a
failure as an empty list (tested). **The "New product" button is shown to managers but disabled until
W-029** and codes are not links yet (the detail screen is W-028). Checked live on the throwaway DB:
20 demo products on first view with **no** browser API request; `milk` → 2 rows, survives refresh;
no match → message; with 65 products, _Load more_ → exactly one request, 15 rows, button gone,
"15 products loaded" announced; archived badge; storekeeper (no product permission) → "No products you
can see yet". **Test data added to `oakebase_web_fe`:** 45 products `TEST-01`…`TEST-45` in the Demo
organization (category Grocery, unit PCS), `TEST-07` archived.
