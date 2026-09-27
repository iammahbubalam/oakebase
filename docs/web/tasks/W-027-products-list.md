# W-027 — Products list (reference feature, part 1)

## Status
BACKLOG

## System
Feature modules

## Objective
The first real screen: the organization's products, first page rendered on the server, more on request, with every async state — the pattern every other list copies.

## Context
Reference feature (MASTER_PROMPT §7). Proves W-007, W-010–W-014, W-018–W-021 end to end.

## Scope
- route `app/(app)/[org]/catalog/products/page.tsx`
- `features/catalog/server/products.ts` loader + mapper to the columns shown: code, name, base unit, category, status
- `features/catalog/queries.ts` `productKeys`, list options
- table (server rows) + load-more footer (client)
- unit and category names resolved from their own lists (UoMs global ≤ 200; categories per organization) — **not per row**
- *New product* button when `can(CATALOG.PRODUCT_MANAGE, org)`
- empty state with the *New product* action

## Non-goals
- search/filter (backend has none — Q-B04)
- product detail (W-028)

## Depends on
W-012, W-014, W-018, W-019, W-021, W-023.

## Backend endpoints
- `GET /api/v1/products?organizationId*&cursor&limit` — List — CATALOG.PRODUCT_READ (filters) @ org
- `GET /api/v1/uoms?cursor&limit` — List — CATALOG.UOM_READ (global)
- `GET /api/v1/categories?organizationId*&cursor&limit` — List — CATALOG.CATEGORY_READ (filters) @ org

## Business rules
Lists out of scope return an empty page, not 403. No total count. Product `code` is unique per organization and **cannot be changed** after creation (`UpdateProductRequest` has no `code`); `barcode` unique per organization (`PRODUCT.BARCODE_TAKEN`); variants are one level deep (`PRODUCT.PARENT_HAS_PARENT`, `PRODUCT.ALREADY_HAS_VARIANTS`); a batch-tracked product needs `shelfLifeDays` (`PRODUCT.SHELF_LIFE_REQUIRED`); `baseUomId` must be an active unit (`PRODUCT.UOM_NOT_FOUND`). Products are archived/activated, never deleted (rule A7).

## Server / client
Page, loader, table rows: server. Load-more footer: client (`*.client.tsx`, reason: pagination state).

## Data flow
Door 1: loader prefetches page 1 into `productKeys.list(orgId)`; UoMs (`["global","uoms"]`) and categories (`productKeys`-style org key) loaded in parallel. Door 2: *Load more*. Staleness 30 s; invalidated by any product mutation.

## States
loading (module skeleton) · empty ("No products yet" + *New product* if allowed) · error (describe + correlation id + retry) · success · refreshing (after a mutation) · no-permission (menu hidden; direct URL → empty list, which the page words as "No products you can see").

## Security
Only the columns shown cross to the client; the full `ProductView` stays on the server.

## Performance
≤ 250 KiB JS (budget); 3 backend calls in parallel on first load; none on the client until *Load more*.

## Accessibility
Table with header cells; code column links to the detail; *Load more* announces how many rows were added.

## Files
- add `src/app/(app)/[org]/catalog/products/{page,loading}.tsx`
- add `src/features/catalog/{index,server,queries,mappers}.ts`, `server/products.ts`, `components/product-table.tsx`
- change `components/layout/nav.ts` (`ready`)

## Acceptance
- first view shows up to 50 products with no client request for them
- *Load more* appends the next 50; the button disappears at the end
- an archived product shows an *Archived* badge
- a user without `CATALOG.PRODUCT_MANAGE` sees no *New product*

## Tests
Unit: mapper, `productKeys`. Component: table states. E2E in W-034.

## Manual check
On the throwaway DB, create 60 products (e.g. a loop of `curl` against `/api/v1/products`, or later the form). Open http://localhost:3000/main/catalog/products → 50 rows, DevTools Network shows no `/api/backend/…/products` request → *Load more* → 10 more, one request, button gone.

## Risks
Without search (Q-B04) the list is only usable for small catalogues — acceptable for the reference feature.

## Open questions
Q-B04

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
