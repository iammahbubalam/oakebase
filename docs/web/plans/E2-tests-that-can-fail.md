# Plan E2 — Tests that fail when the code is broken (audit H-4, M-8)

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

Status: **BUILT 2026-10-11 (awaiting hand check)** — approved by the owner. Built as two table-driven files plus two guards instead of per-area files (one place to read, nothing to forget): `features/org-scope.test.ts`, `org-scope-guard.test.ts`, `mutation-invalidation.test.ts`. Findings while building: identity users/roles are scoped by the backend through the `organizationId` query (fine); customer/supplier address, contact and interaction sub-lists have no check of their own but sit behind their parent's check in the same render (allow-listed with the reason); goods receipts did not mark the purchase order list stale (fixed); `mySessionsKeys` was a raw `["me","sessions"]` key (now `globalKey`, closes L-2); a sleep in the order-form test replaced by waiting for the request (L-3). Source: `docs/web/audits/frontend-audit-2026-10-11.md`.

## Goal

Two safety behaviours are proven by no test today. Remove the cross-organization check from a loader, or the cache
invalidation from a mutation, and all 799 tests stay green. After E2 each of them fails a test when removed, for every
place it exists — and a rule in the lint/test suite keeps new ones honest.

## What is unprotected (measured)

1. **Cross-organization check (H-4).** 22 places compare `view.organizationId !== organizationId` and throw a 404
   (`catalog/products` ×2, `customer/customers`, `supplier/suppliers`, `purchasing/{orders,receipts ×2,invoices ×2,payments ×2,direct}`,
   `sales/{orders,deliveries ×2,invoices ×2,receipts ×2}`). The audit's mutation (`if (false && …)`) passed 682/682. The same
   check on identity (users, roles), organization (branches, warehouses) loaders is **not verified to exist** — E2 checks and, if
   missing, reports it (a missing check is a finding, fixed in this slice when the backend also returns the foreign record).
2. **Cache invalidation (M-8).** 24 `mutations.ts` files declare `invalidates` (and `refresh`); replacing it by `[]` left the
   sales tests green, and the e2e cannot catch it because it reloads the page. A stale list after a save is a real bug class.

## Design

- **Loader test, one table-driven file per area** (`features/<area>/loaders.org-scope.test.ts`): mock only `serverApi`
  (`@/data/api/server`) to answer `GET …/{id}` with a record of **another** organization; call every `load…Detail`
  /chooser loader; expect an `ApiError` 404 with the module's own *not found* code — the same code a nonexistent id gives
  (rule 16: foreign and fake must look identical). A second case with the **same** organization returns the record, so the
  test cannot pass by always throwing.
- **A guard test** (`features/org-scope-guard.test.ts`): reads every `*/loaders.ts`, finds each exported function that calls
  `serverApi.GET("…/{id}")` and demands it either contains the organization comparison or is on a short, commented allow-list
  (a loader that only returns reference data). A new detail loader without the check then fails the build.
- **Mutation tests, one table-driven file per area** (`features/<area>/mutations.invalidation.test.tsx`): render each hook with a
  `QueryClient` whose `invalidateQueries` is spied, mock the HTTP boundary to succeed, run the mutation, and assert the exact
  keys invalidated (the list key for the organization, the detail key, hub counts if any) and that `router.refresh` is called
  when the hook says `refresh: true`. A **guard** asserts no hook declares `invalidates: () => []` without a comment saying why.
- Keep tests honest: after writing, repeat the audit's mutations (drop the check in 3 loaders; empty `invalidates` in 3 mutations)
  and show each fails; restore from a scratchpad copy.

## In scope

All 22 org-check sites; all 24 mutation files; the two guard tests; fixing any missing check this finds.

## Out of scope

Backend-side scoping (already tested there). e2e for cross-organization (the audit confirmed the runtime behaviour; the
unit tests are the regression net). Behaviour changes other than a missing check.

## Files

New: `features/{purchasing,sales,catalog,customer,supplier}/loaders.org-scope.test.ts` (+ identity/organization if applicable) ·
`features/org-scope-guard.test.ts` · `features/{purchasing,sales,catalog,customer,supplier,inventory,identity,organization}/mutations.invalidation.test.tsx` ·
`features/mutation-guard.test.ts`. Edited only if a check is missing: that loader. Docs: audit fix log, PROGRESS, change-log, HANDBOOK
trap ("a safety behaviour needs a test that fails without it").

## Tests and rules guarded

Rule F5/16 (foreign = not found, same code); rule E6 (every write states what it made stale). Mutation checks as above are part of the
slice and reported.

## How the owner verifies by hand

1. `pnpm test` — green; the output names the new files.
2. Edit one loader: change `view.organizationId !== organizationId` to `false` -> `pnpm test src/features/sales` fails with the loader's
   test name. Undo.
3. Edit one mutation: `invalidates: () => []` -> its test fails. Undo.
4. Add a throwaway `loadFooDetail` without the check -> the guard test fails.

## Open questions

None blocking.
