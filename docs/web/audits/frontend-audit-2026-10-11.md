# Frontend audit — 2026-10-11

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

Auditor: `frontend-auditor` (whole app, one pass). Verdict: **not done** — 4 HIGH, 0 BLOCKER.
Gates: `pnpm check` green (682 tests, 1 known lint warning), `pnpm build` green, `pnpm e2e` 49/49.
Throwaway DB `oakebase_web_fe2` received one more e2e run (E2E… organizations). Port 3000 untouched.

Covered in depth: purchasing, sales, inventory, policies, shared data/domain/session code, ESLint config, secrets scan.
Sampled: customer, supplier, identity, organization, catalog. Accounting is a placeholder.
Not covered: visual polish, screen-reader pass, bundle sizes (no budget script W-077).

## HIGH
- **H-1** Date filters (movement ledger, supplier statement) send `2026-10-01` to date-time params -> `COMMON.VALIDATION_FAILED`, filter bar disappears, URL edit is the only way back. Same for a partial "Product ID" in the ledger. Files: `inventory/movements/components/movement-filters.client.tsx:34-77`, `purchasing/statement/components/statement-filters.client.tsx:20-38`, `inventory/movements/schemas.ts`, `purchasing/statement/schemas.ts`. W-059 is REVIEW but its "date range in URL" item fails. Fix: convert to org-timezone instant, product picker, validate in schema, keep filter bar on error.
- **H-2** "Choose a document" steps read all history with `allPages` and filter client-side: `sales/invoices/loaders.ts:79`, `sales/receipts/loaders.ts:70`, `purchasing/invoices/loaders.ts:90`, `purchasing/payments/loaders.ts:93`. Past 25 pages `allPages` throws a plain `Error`, `attempt()` rethrows it -> generic error page. Up to 25 sequential requests per visit. Backend has no unpaid/uninvoiced filter and no thread exists. Fix: shared thread asking for `?paymentStatus=` / `?uninvoiced=`; meanwhile a bounded first page + search.
- **H-3** (docs) Task files W-049, W-050, W-052…W-061 were overwritten to 2–5 lines by commits `b634385` and `166a135`; Scope/Acceptance gone, including the REVIEW tasks W-054…W-059. Restore from `a0a6ff5` / `63f31bf`, append slice notes instead.
- **H-4** (test cannot fail) Cross-organization record check has no test in ~15 detail loaders (e.g. `sales/orders/loaders.ts:58`). Mutation `if (false && …)` left 682/682 green. Runtime check works. Fix: one stubbed-`serverApi` test per loader expecting 404.

## MED
- **M-1** Invoiced/paid delivery and receipt still offer "Record … invoice" pre-filled with the full quantity; backend refuses ("A line bills more than the delivery still has unbilled"). `sales/deliveries/components/delivery-detail.tsx:57`, `purchasing/receipts/components/receipt-detail.tsx:43`, `sales/invoices/schemas.ts:101-113`. Needs backend thread (billed quantities).
- **M-2** Order/PO forms support only the product base unit; "unit" is in W-054/W-062 scope and the gap is unrecorded. Add unit picker from conversions or record the deviation (ADR).
- **M-3** (latent) Sales invoice form always sends `unitPrice`, disabling the backend's exact billing from the order quote; invoice line response has no `lineTotal`. `sales/invoices/schemas.ts:147-157`.
- **M-4** Price-suggestion race: after waiting, only product is compared, not customer; a late answer can fill another customer's price. `sales/orders/components/order-form.client.tsx:97-112`.
- **M-5** `*_FILTERS` accept any text for `from`/`to`/ids (rule D4); `/sales/invoices?from=garbage` shows an error. `loadSalesOrdersPage` sends `customerId/from/to` the endpoint ignores.
- **M-6** Accessibility: 7 filter inputs have unlinked labels (FormField render ignores field wiring); `/purchasing/direct/new` has no `h1`.
- **M-7** Direct-purchase form is off the recipe: native selects, no live total, `form.watch` (the lint warning), lands on list, no tests. W-058 is REVIEW.
- **M-8** Removing `invalidates`/`refresh` in `sales/receipts/mutations.ts:18-19` leaves all tests green; e2e reloads so cannot catch it. Add a mutation-hook invalidation test.

## LOW
L-1 roles table has no error state. L-2 `identity/sessions/keys.ts` raw key outside `orgKey`. L-3 real-timer sleep in `sales/orders/components/order-form.test.tsx:100`. L-4 e2e base URL defaults to :3000. L-5 placeholder page shows developer text. L-6 `inventoryLinks` in `inventory/server.ts`; `reversalLinkOf` duplicated (receipts + deliveries) -> move to `domain/`. L-7 not-found pages answer HTTP 200. L-8 docs: PROGRESS "Next action" garbled and says 679 tests; W-025 and W-070 still BACKLOG though built; new traps (400 `SALES.PRICE_REQUIRED`, RHF appended rows dirty, backend does not mark reversed documents) missing from HANDBOOK; `allPages` missing from catalog; no ADR for base-unit-only / explicit invoice price.

## Mutation checks: 2 of 4 caught
Caught: customer overpayment, invoicing permission. Survived: cross-org check (H-4), cache invalidation (M-8).

## Already known (audit-2026-10-10)
Fixed: P-01…P-10, P-13…P-18, P-27, P-30, P-39, P-47, P-50. Partly: P-11, P-44, P-46. Still open: P-12/F-004, P-19, P-21, P-22, P-24, P-25/F-003, P-26, P-29/F-001,F-002, P-34, P-35, P-36, P-38, direct-purchase lint warning.

## Verdict
Not done. Blocking: H-1…H-4. Certain: H-1, H-3, H-4, M-1, M-5, M-6, M-8 and the gates. From code reading only: H-2 (thresholds estimated), M-3, M-4.

## Fix log
- **E1 (2026-10-11)** closes H-1, M-5, M-6 and L-1 (see `../plans/E1-filter-handling.md`). Open: H-2, H-3, H-4, M-1…M-4, M-7, M-8, L-2…L-8.
- **E2 (2026-10-11)** closes H-4, M-8, L-2, L-3 (see `../plans/E2-tests-that-can-fail.md`). 20 loaders × 2 cases, a guard over every `loaders.ts`, 94 mutation hooks checked for scoped non-empty invalidation, 9 document-chain expectations. Mutation checks: 3 loaders and 4 hooks broken on purpose, every one failed a test. Open: H-2, H-3, M-1…M-4, M-7, L-1(done in E1), L-4…L-8.
- **E3 (2026-10-11)** closes H-3 and L-8: the 12 overwritten task files restored from their last full version (`a0a6ff5`, `63f31bf`, `71db6d4`) with the slice notes kept at the end and statuses taken from the tracker; W-025 and W-070 moved to IN_PROGRESS (tracker counts 8/59/19); ADR-036 (base unit only) and ADR-037 (explicit invoice price) written; `allPages`, `DateRangeFilter`, filter-fields and the date helpers added to the component catalog; HANDBOOK traps added in E1/E2. Open: H-2, M-1…M-4, M-7, L-4…L-7.
- **E4 (2026-10-11)** — H-2 and M-1 mitigated and handed to the backend: threads F-005 (payment-status filter) and F-006 (billed quantity + invoice-status filter) opened; the four choosers take a supplier/customer filter (`PartyFilter`, passed to the endpoint) and an over-long history now shows "narrow the list" (`WEB.LIST_TOO_LONG`, an `ApiError`) instead of the generic error page. **Not closed**: they still read the whole history until the backend filters exist; M-1 (button on an invoiced document) stays until F-006. Open: H-2 (until F-005), M-1 (until F-006), M-2…M-4, M-7, L-4…L-7.
- **E5 (2026-10-11)** closes M-4 and M-7. M-4: a price-suggestion answer for a previous customer is ignored, and a price from a suggestion that no longer applies is cleared (test fails without the customer check). M-7: the direct-purchase form rebuilt on the document-form recipe (type-ahead supplier and products, exact live totals, at least one product, cost not pre-filled with 0, only the user's own warehouses, batch details only for tracked products and never sent for others, no React Compiler warning). **Found on the way:** the form was reachable only by typing its URL (the list had no button) and an empty purchase was accepted by the schema — both fixed; and no form guarded against a second submit while the first was running — `useSubmitForm` now ignores it (all forms). Open: M-1 (F-006), H-2 (F-005), M-2 (ADR-036, needs a unit picker), M-3, L-4…L-7.
- **F11 / plan-21 adoption (2026-10-11)** closes H-2 and M-1: the backend shipped the filters and billed quantities (F-005, F-006 → RESOLVED); the choosers ask for only what is owed / still billable, the invoice forms offer only what is still unbilled, delivery and receipt pages show their invoicing state and hide "Record invoice" when nothing is left. F-002/F-003/F-004 adopted too (session timezone and currency, "This device", backend running balance). Open: M-2 (unit picker), M-3 (invoice price from the order), L-4…L-7.

- **F11 unit picker (2026-10-11)** closes M-2: sales order, quick sale, purchase order and direct purchase lines can be entered in any unit the product converts to (`ProductUnitSelect`; changing the product resets the unit; price suggestions follow the chosen unit and are not offered for a non-base unit on a new customer). Tests: unit-choices, select, both order forms; mutation check (remove the unit reset → test fails); e2e `sales-orders.spec.ts` carton order. Gates: check ✓ 1143 tests, build ✓, budget ✓ 0 over, audit ✓, e2e 101 passed. Open: M-3, L-4…L-7.

- **G1 e2e journeys (2026-10-11)**: new `suppliers.spec.ts` (create, taken code, search, edit terms, contact/address add and remove, archive/activate), `identity.spec.ts` (create user, taken username, create role, assign/revoke, deactivate/activate) and an address/contact test on customers. **Two real bugs found by them and fixed:** (1) adding or editing a customer/supplier address always failed with "the request could not be read" — the request carried `defaultOrFalse`, a getter the backend publishes in its OpenAPI but refuses (unit tests had asserted the field, so they agreed with the bug); thread F-007 asks the backend to hide it. (2) the role form showed "Something went wrong." instead of "Select at least one permission." (message wrapped in an Error); test added. Gates: unit 1144, e2e 111, lint/format/api-check ✓.
