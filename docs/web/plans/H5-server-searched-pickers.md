# H5 — Server-searched pickers (review item H-5)

Status: **APPROVED ("go", defaults accepted) — **ALL FOUR SLICES BUILT AND VERIFIED (2026-10-17).****
Source: `docs/web/audits/frontend-principal-review-2026-10-11.md` H-5 ("largest remaining item").

## 1. Problem, measured

Every order, sale, invoice, receipt, payment, transfer, count and price form, and every document list with a
customer / supplier / product filter, reads the **whole** customer, supplier or product table before it renders:

- `data/api/all-pages.ts` walks the cursor list, 200 a page, **at most 25 pages = 5 000 rows**, then fails with
  `WEB.LIST_TOO_LONG` ("There are too many to list at once").
- 16 pages call `loadCustomerOptions` / `loadSupplierOptions` / `loadProductOptions`; 11 call the `…FilterOptions`
  twins. Each is up to 25 sequential requests **before the page paints**.
- The whole list is serialised into the page (RSC payload) and handed to `OptionPicker`, which filters it in the
  browser. A 20-line order holds the list once per line.

Effect for a distributor with 5 000+ retail customers or a few thousand products: the sales order, quick sale,
invoice and receipt screens stop opening. Below that limit they are slow and heavy. Today the customer list is small, so
nothing is visibly broken — this is a plan to fix it **before** it is.

## 2. Goal

A picker asks the server for the few rows that match what the person typed. No page reads a whole table to
fill a picker. The limit disappears; page load no longer depends on how many customers exist.

## 3. What the backend already gives (verified, no backend change needed)

- `GET /customers`, `/products`, `/suppliers` take `q` (`organizationId`, `q`, `cursor`, `limit`; default 50).
  Rule (core plan 19c, `SearchText`): **code starts with it OR name contains it**, case-insensitive, max 100
  characters, indexed (`V16__search_indexes.sql`: `text_pattern_ops` on code, trigram on name).
- `GET /customers/{id}`, `/products/{id}`, `/suppliers/{id}` return one row — used to show the label of an
  already-chosen value without loading a list.
- `/uoms` is global and short; it stays a whole read (it is not a picker over a growing table).
- `/accounts` has no `q`, but a chart of accounts is hundreds of rows, not thousands: **out of scope** (see §4).

`q` does not match a customer's **phone**, but the backend already has the exact lookup `GET /customers/lookup?phone=`
(used by the customers page). **Decision (replaces the F-013 default):** when the typed text is a phone number
(6–15 digits, however written) the customer search also calls that lookup and puts the hit first, so the counter
still types a number — no regression, no backend thread.

## 4. Scope

In:
1. New pattern `SearchPicker` (client): type-ahead whose suggestions come from a server search, not a prop list.
2. One search function per kind — `searchCustomers`, `searchSuppliers`, `searchProducts` — shared by every consumer.
3. Replace `OptionPicker` + `load…Options` in every **form** (customer / supplier / product pickers).
4. Replace `PartyFilter` / product filter options on the **document lists** with the same picker (URL stays the state, rule D4).
5. Delete `load…Options` / `load…FilterOptions` for these three kinds once nothing calls them; keep `allPages` only for
   `uoms` and the short lists that stay whole (tests updated).

Out:
- Accounts, roles, users, locations, org units, units of measure, tax codes — short lists; they stay selects /
  `OptionPicker`. (`OptionPicker` stays as the component for short lists.)
- Backend changes (phone search is a thread, §3).
- Redesigning the forms themselves (M-3/M-4/M-7 are separate).
- The product `baseUomId` / `unit` / `batchTracked` extras: a chosen product still needs them (§5.3).

## 5. Design

### 5.1 `SearchPicker` (components/patterns/search-picker.client.tsx)
Same look, keyboard model and ARIA as `OptionPicker` (combobox + listbox, arrows / Enter / Escape, mousedown
pick). Differences:
- Props: `search(text, signal) => Promise<PickerOption[]>`, `value` (id), `selected?: PickerOption` (the label to
  show for the current value — supplied by the server page for edit forms and for URL filters), `onChange(id, option)`.
- Suggestions: debounced (250 ms) TanStack Query keyed `[kind, orgId, text]`, `limit` 20, `staleTime` 30 s so
  the same text does not re-ask. Empty text on focus shows the first 20 (alphabetical by the server's order).
- The chosen option is kept in component state, so the label stays after the list changes; `onChange` passes the
  whole option so a form can keep `baseUomId` etc. beside the id.
- States spoken to the user: "Searching…", "No match for ‘xyz’", and a calm "Couldn't search — try again" (never
  a blank box). A `COMMON.FORBIDDEN` read (person may not read products) shows the same "Not available to you" text
  the app uses elsewhere.
- No match on blur → clears the value (same rule as today); an exact code typed whole selects it (a code is a
  start-of-code match, so the first suggestion is the exact one — checked in tests).

### 5.2 Search functions (features/<area>/<object>/search.ts, one per kind)
`searchCustomers(orgId)`, `searchSuppliers(orgId)`, `searchProducts(orgId)` return the `search` function a picker
needs: call the generated client with `q`, `limit: 20`, only `ACTIVE` rows (filter on the server where the list
has `status`, else drop archived from the page — state which in slice 1), map to `PickerOption`
(`CODE — Name`, `keys: [code]`). Documents lists search **all** statuses (a ledger must find an archived party).

### 5.3 Product extras
A product line needs the unit and batch flag. Today they come from the whole options list. After: the search
mapper keeps `{ baseUomId, batchTracked }` on the option; the units list (`/uoms`, short) is still read once per page
for unit codes. A line picked from search carries them; an existing line (edit / detail) resolves its product
through `GET /products/{id}` (already used by `loadBaseUnitsOf`).

### 5.4 URL-state filters
`PartyFilter` and the product filter take `value` (id from the URL) and the page resolves only that one row
server-side (`GET …/{id}`, 404/403 → shows the id-less state "Not found, or not available to you.") instead of the
whole list. Choosing / clearing still `update({ param })`.

## 6. Slices (each: unit tests, affected e2e specs, `pnpm check`, owner hand-check, proposed commit)

1. **Pattern + customers.** `SearchPicker`, `searchCustomers`, `getCustomer` label resolution; convert the sales
   order form, quick sale, sales invoice/receipt new pages, the three sales list filters, standing order, prices.
   e2e: create 60 customers via the backend helper, find the 57th by typing.
2. **Suppliers.** Purchasing order, direct purchase, invoice/payment new pages, the five purchasing list filters.
3. **Products.** Order lines (sales + purchasing), quick sale lines, direct purchase lines, transfers, counts,
   adjustments, price form, template form, movements / reservations filters — the one with `baseUomId`/`batchTracked`.
4. **Retire.** Delete the unused `load…Options` / `…FilterOptions`, `LIST_TOO_LONG` stays only for what still uses
   `allPages`; a **grep gate test** fails if a customer/supplier/product page imports `allPages` (so it cannot creep back).
   Docs: `component-design.md` catalog, HANDBOOK recipe R-picker, ADR, PROGRESS, close H-5 in the review file.

## 7. Files (by path)

New: `components/patterns/search-picker.client.tsx` (+ `.test.tsx`), `features/customer/customers/search.ts`,
`features/supplier/suppliers/search.ts`, `features/catalog/products/search.ts`, `e2e/pickers.spec.ts`,
`features/no-whole-table-pickers.test.ts` (grep gate), (no F-013 thread: the phone lookup exists).
Changed: the 16 form / `new` pages and 11 list pages listed by
`grep -rn "load\(Customer\|Supplier\|Product\)\(Filter\)\?Options" web/src`, `components/patterns/party-filter.client.tsx`,
`features/*/server.ts` barrels, `data/api/all-pages.ts` tests, the docs in slice 4.
Never touched: `core/`, `docs/core/`, `src/generated/`, the owner's `web/next.config.ts`.

## 8. Tests

- Unit (`search-picker.test.tsx`): debounce (one request for fast typing), stale answer ignored when text changed,
  keyboard model, exact code selects, no match clears, error and empty states, `selected` label shown, option passed to `onChange`.
- Mapper tests: `searchProducts` keeps `baseUomId`/`batchTracked`; archived dropped for forms, kept for filters.
- Per-form regression: existing form tests updated to the new picker (they still prove the request body — ids, quantities, never a label).
- Grep gate: no customer / supplier / product picker reads `allPages`.
- e2e `pickers.spec.ts` against the real backend: 60+ customers and products; find one by code prefix and by name fragment;
  a sales order is created end to end using a searched customer and searched product; a list filter set from the URL
  shows the label; a person who may not read products sees the calm text, not a crash.
- Mutation check: break the debounce / stale-answer guard → a unit test goes red.
- Performance proof (`pnpm budget` + a measured request count): the sales-order page makes 0 whole-table reads;
  with 1 000 customers seeded the page makes the same number of requests as with 3.

## 9. How the owner verifies by hand

1. `make fresh`, `make demo`, start the stack.
2. Sales → New order: open the network tab. The page loads with **no** `/customers?limit=200` calls. Click the customer
   box, type two letters → one request `/customers?q=…&limit=20`; pick one.
3. Add a product line: type a code prefix → suggestions; pick → the unit shows beside the quantity.
4. Sales → Invoices, choose a customer in the filter; reload the page → the box still shows the name, the list is narrowed.
5. Seed lots (`make demo` plus the e2e helper script) and repeat steps 2–3: same speed.
6. Sign in as a person without product read → the product box says it is not available; nothing crashes.

## 10. Risks

- Many suggestion requests: debounce + `staleTime` + `limit 20`; the backend search is indexed.
- A form that needs the product's unit before the person picks: handled by carrying the option (§5.3).
- Hydration / focus races in e2e: use `networkidle` before typing (already the house rule).
- `OptionPicker` lookalikes: both components share the listbox markup — extract it only if the duplication is real
  after slice 1 (no abstraction before a second user; here the second user exists, so extract then).

## 11. Open questions (each has a default — "go" accepts all)

1. ~~Customer phone lookup~~ — answered: the existing `/customers/lookup` covers it (see §3).
2. Suggestions per search: 20 (default).
3. Should a form with zero typed text show the first 20 on focus (default) or nothing until two characters are typed?

## 12. Slice 1 — built (customers)

- `components/patterns/search-picker.client.tsx` (+ tests): debounced server search, stale answers ignored, a name typed and
  tabbed past is still resolved (`settle`), calm states for searching / no match / not allowed / failed.
- `components/patterns/search-filter.client.tsx` — the URL-state twin of `PartyFilter` for long lists.
- `features/customer/customers/{search.ts, components/customer-filter.tsx, components/customer-search-filter.client.tsx}`;
  `loadCustomerOption` (one read for the label of a chosen id); `canReadCustomers`.
- Converted: sales order form, quick sale, the customer filter of deliveries / invoices / receipts lists and of the invoice
  and receipt "pick the document" screens. `loadSalesOrderReferences` no longer returns customers.
- Found by the e2e run: a server component cannot pass a search function to a client component (so the filter builds its own
  search inside a `.client` file); quick typists tab away before the answer arrives (`settle`).
- Tests: unit (picker, search, forms moved onto a fake customer backend `test/fake-customers.ts`), e2e `pickers.spec.ts`
  (60 customers; finds the 57th by name, by code, by phone; filter label from the URL; unknown id).

## 13. Slice 2 — built (suppliers)

Same pattern as customers: `features/supplier/suppliers/{search.ts, components/supplier-filter.tsx,
components/supplier-search-filter.client.tsx}`, `loadSupplierOption`, `canReadSuppliers`, `toSupplierOption` (`Name (CODE)`).
Converted: the purchase order and direct purchase forms (the supplier from `?supplierId=` arrives as `defaultSupplier`, read
once) and the supplier filter of receipts, invoices, payments and direct purchases plus the invoice / payment "pick the
document" screens. `loadSupplierOptions` and `loadSupplierFilterOptions` are deleted; the reference loaders no longer read
suppliers. Tests: `search.test.ts`, the two form tests on a fake supplier backend (`test/fake-suppliers.ts`), e2e
`pickers.spec.ts` (60 suppliers: found by name, by code with an immediate tab-away, filter label from the URL).

## 14. Slices 3 and 4 — built (products, retire)

- `features/catalog/products/{pick.ts, use-product-registry.ts, components/{product-filter, product-search-filter.client, product-name.client}}`, `loadProductPick`, `loadBatchTrackedIds`, `canReadProducts`; `ProductPick` = label + code + name + base unit (id and code) + batch flag.
- Converted: sales lines editor (sales order, quick sale), purchase order and direct purchase lines, adjustment form, transfer form, count sheet's "Add a product", customer price form, standing-order (template) form, and the product filter of the movement ledger and reservations (a reservation row names its product through `ProductName`). The receive form and transfer detail learn batch tracking from one read per line product, not the catalog.
- Deleted: `loadProductOptions`, `loadProductFilterOptions`, `loadCustomerOptions`, `loadCustomerFilterOptions`, `loadPurchaseOrderReferences`, `loadDirectPurchaseReferences`, `loadSalesOrderReferences`. `features/no-whole-table-pickers.test.ts` fails if a file combines `allPages` with these endpoints or asks them for a page of 200 (mutation-checked both ways).
- A form whose line needs to know the product long after the search (base unit, batch flag) keeps it in a `ProductRegistry` filled by `onChange(id, option)`.
- Found on the way: **F-013** (backend bug: creating a role whose code exists in two other organizations answers 500).
- Verification: `pnpm check` ✓, unit 1 457, full e2e 180/180 against a backend built from HEAD.
