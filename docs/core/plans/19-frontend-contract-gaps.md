# Plan 19 — close the frontend's contract gaps

Status: **approved 2026-09-27** (owner), with the order of work below. **Complete 2026-09-28** — the owner asked for the 19f decisions and open questions 2–9 to be decided on the business and on industry practice rather than put back to them; each decision and its reasoning is under "19f" and "Open questions" below. Source: the web app's API audit
(`docs/web/backend-handoff.md` items 3–7; evidence in `docs/web/architecture/api-inventory.md`
"Gaps and surprises" and `docs/web/open-questions.md` Q-B03…Q-B09). Items 1–2 of the same handoff
are in plan 18 (slices 18f, 18g).

## Goal

The web app can show a document list or detail without per-row lookups, find a product, customer
or supplier by typing, see what is in a warehouse, and safely retry a master-data create. Nothing
in the business rules changes. Item 7's three decisions are presented here for the owner; none is
implemented without an answer.

## In scope

### 19a. Published batch name lookups (handoff item 3, first half)

The building block 18e and 19b both need. Each owning module publishes one batch read:

| Module | Method on its published query | Returns |
|---|---|---|
| `catalog` | `ProductQuery.summariesOf(Collection<UUID>)` | `Map<UUID, ProductSummary(id, code, name)>` |
| `catalog` | `UomQuery.summariesOf(Collection<UUID>)` — new published interface | `Map<UUID, UomSummary(id, code, name)>` |
| `customer` | `CustomerQuery.summariesOf(Collection<UUID>)` | `Map<UUID, CustomerSummary(id, code, name)>` |
| `supplier` | `SupplierQuery.summariesOf(Collection<UUID>)` | `Map<UUID, SupplierSummary(id, code, name)>` |
| `organization` | `WarehouseQuery.summariesOf`, `BranchQuery.summariesOf` | `Map<UUID, WarehouseSummary / BranchSummary(id, code, name)>` |

- One `WHERE id IN (:ids)` query each, whatever the size of the collection; empty in → empty out,
  no query. Unknown ids are simply absent from the map — the caller shows the id.
- **No permission check**, like every published query (`OrganizationQuery`'s class comment): the
  calling service has already authorized the caller for the document that references these ids.
- Each module publishes its own small `*Summary` record in its `api/view`. Not one shared
  `NamedRef` in `shared` — see open questions.
- Javadoc on each: **current** code and name, for display. Not a legal snapshot: an invoice's
  printed customer name is a later, separate concern (a snapshot column on the document).

**19a done 2026-09-27.** As planned: `ProductQuery`, `CustomerQuery`, `SupplierQuery`,
`WarehouseQuery`, `BranchQuery` each gained `summariesOf`; `UomQuery` is the new published interface
(implemented by `UomService` beside `UomConverter`). Per-module `*Summary(id, code, name)` records —
open question 7's recommendation, taken since it was unanswered and is cheap to reverse. Each is one
JPQL constructor query over `id IN (:ids)`; empty input returns without a query. Tests: one per
method in the module's published-API IT (raw-SQL rows; code and name returned, unknown id dropped,
four ids = one statement, none = zero), via a new `support/StatementCount` helper that 19b's
page-level check will reuse. Mutation-checked: a per-id `findById` loop fails the one-statement
assertion.

### 19b. Names on document responses (handoff item 3, second half)

Additive fields, so nothing that reads today's responses breaks:

- Headers: `customerCode` + `customerName` (sales order, delivery, sales invoice, customer receipt,
  due delivery, recurring template), `supplierCode` + `supplierName` (purchase order, goods receipt,
  supplier invoice, supplier payment, direct purchase), `warehouseCode`, `branchCode` where the
  document carries those ids.
- Lines: `productCode`, `productName`, `uomCode`.
- Journal entry lines: `accountCode`, `accountName` — inside `accounting`, no published call.
- Role assignments (`AssignmentView`): `roleCode`, `roleName` (inside `identity`) and `scopeName`
  (organization / branch / warehouse, via `organization`'s published queries — `identity →
  organization` is an allowed direction).
- Stock movements: `productCode`, `productName`. **Not** on the published `StockMovementView` —
  that record is what `StockLedger` hands back to `purchasing`/`sales` inside their posting
  transactions, and a name lookup there would put a catalog query on every posting. The HTTP
  layer wraps it in an `inventory/internal/web/view` response with the names instead.
- The rule for every response and every page: collect the referenced ids, **one batch call per
  referenced type**, then map. A 50-row page costs the same number of name queries as one row.

**19b done 2026-09-27.** 18e already did this for the seven document types it listed. 19b did
the rest:
- **Sales orders and purchase orders:** header names, and product code/name and unit code on lines.
- **Due deliveries and recurring templates:** customer, branch and warehouse names, and product and
  unit names on lines and slots.
- **Customer prices:** product and unit names.
- **Role assignments:** `roleCode`/`roleName` and `scopeCode`/`scopeName`. `scopeCode` is added
  beyond the plan — a branch or warehouse code is what a screen shows. The names come from a
  read-only `RoleAssignmentService.describe`; `assign`/`forAccount` are unchanged.
- **Stock-movement list:** a new `StockMovementListView` in `inventory/api/view` — the guide puts a
  module's HTTP records there once it publishes an `api/view`. The published `StockMovementView`
  that postings return stays name-free.

The truth test found two real defects, both fixed:
- `SalesOrderLineResponse.lineTotal` is null on an unpriced line but was not marked `@Nullable`.
- Creating a recurring template answered `createdAt`/`updatedAt: null`, because the response was
  built before the flush that stamps them; it now uses `saveAndFlush`.

Tests:
- `SalesDocumentListIT` covers order and movement names, plus page-cost checks for the order and
  movement lists.
- `IdentityApiIT` checks role and scope names on the grant and in the list.
- `OpenApiTruthIT` now also covers an unpriced draft, a warehouse-scoped assignment, a template and
  its due list, and a customer price.

Mutation-checked: resolving sales-order names per row fails the page-cost test.

### 19c. Search on product, customer and supplier lists (handoff item 4 / Q-B04)

Plan 18 put full-text search out of scope ("lists filter on exact fields only"); this is the
owner's call to bring a small, prefix/contains search in.

- Optional `?q=` on `GET /api/v1/products`, `/customers`, `/suppliers`. Trimmed; blank means no
  filter; longer than 100 characters is `COMMON.VALIDATION_FAILED`.
- Matches **code starting with** `q` or **name containing** `q`, both case-insensitive. `%`, `_`
  and `\` in `q` are escaped — they match themselves, not as wildcards.
- Same `{items, nextCursor}` envelope and `(code, id)` order as today; combines with the existing
  filters (`stage` on customers). A cursor is only valid with the `q` it was issued for — changing
  the search starts from the first page (the client already does this when the input changes).
- **Index decision, measured** (PostgreSQL 18.6, a throwaway database, 100 000 products in one
  organization, query shape exactly as the endpoint will issue it, `LIMIT 51`):

  | Case | Existing `(organization_id, code)` index only | + `pg_trgm` GIN on `lower(name)` and `lower(code) text_pattern_ops` |
  |---|---|---|
  | common term (`milk`, ~10% of rows) | 0.58 ms — walks the code index, stops after 51 hits | 0.33 ms — planner still picks the code index |
  | rare term (`#99999`, 1 row) | **49.4 ms** — walks all 100 000 rows | **0.56 ms** — bitmap OR of the two new indexes |

  Decision: **both indexes**. Without them a search for something rare scans the whole list, and
  that is exactly the search a picker user types. `pg_trgm` is a **trusted** extension on this
  PostgreSQL (`pg_available_extension_versions.trusted = t` for 1.6), so the database owner can
  create it without superuser — the migration works on a managed Postgres too. `text_pattern_ops`
  because the database collation is not `C`, and a plain btree cannot serve `LIKE 'x%'` under it.
  Codes are stored upper case (`Code` normalizes), so the query and the index both use `lower()`.

**19c done 2026-09-28.**
- **`?q=`** on `GET /products`, `/customers`, `/suppliers`. Code starts with it or name contains it,
  case-insensitive; `%`, `_` and `\` match themselves. Combines with `stage` on customers. A blank
  `q` is no filter; longer than 100 characters is 400 `COMMON.VALIDATION_FAILED`.
- **`platform/api/web/SearchText`** turns the parameter into the two patterns. Each module runs a
  **native** search query only when `q` is given, and the unfiltered lists are untouched.
- **Why native:** `lower(code)` must be written exactly as the index expression, and JPQL over the
  converted `Code` attribute would need a cast that no longer matches it.
- **`V16__search_indexes.sql`** as designed.
- **Re-measured after writing the code**, on 100 000 rows with the exact SQL sent (`ESCAPE`
  included): a rare term uses a BitmapOr of both new indexes, 0.37 ms; a common term walks the code
  index, 0.5 ms.
- **Tests:** `SearchTextTest` (3, unit), and `ListSearchIT` (4, raw SQL) — prefix vs contains, case,
  a literal `%` and `_`, `q` + `stage`, suppliers, blank and too long, all walked at `limit=2`.
- **Mutation-checked:** disabling the escaping fails the literal-wildcard test.

### 19d. Stock on hand for a warehouse (handoff item 5 / Q-B05)

- `GET /api/v1/inventory/balances?warehouseId=` with `productId` now optional. With `productId`:
  unchanged (today's list for one product). Without: a cursor page of the warehouse's balance rows
  with `productCode`/`productName` (19a), `INVENTORY.READ` at warehouse scope as today.
- **Order: `(product_id, batch_id)`, not product code.** Ordering by code needs `catalog`'s table in
  `inventory`'s query, which rule 4 forbids. The primary key `(warehouse_id, product_id, batch_id)`
  serves this order exactly. Showing the page sorted by code is the client's job within a page; if
  a code-ordered stock list becomes a real need, it is a reporting read model — deferred with
  reporting. (Open question below.)
- Rows at zero on hand and zero reserved are left out by default (`stock_balance` keeps a row after
  it empties); `?includeEmpty=true` shows them.

**19d done 2026-09-28.**
- **Shape corrected (owner, 2026-09-28):** the plan said "with `productId`: unchanged (the array);
  without: a cursor page", which is one endpoint with two response shapes. `GET
  /inventory/balances` is now **always** `{items, nextCursor}`, and `productId` (and `batchId`) are
  optional filters. The old array shape is gone; the web app had not built this screen.
- **Rows:** a new `StockBalanceListView` carries each row's `productCode` and `productName` — one
  `ProductQuery.summariesOf` per page — beside the balance fields. The published `StockBalanceView`
  is unchanged.
- **Order:** `(product_id, batch_id)`, exactly the primary key; rule 4 keeps catalog's `code` out.
- **Empty rows:** hidden unless `includeEmpty=true`.
- **Out of scope:** an out-of-scope warehouse is still 404 `WAREHOUSE_NOT_FOUND`, identical to a
  nonexistent one, as the movement and reservation lists already answer. For a warehouse-scoped
  list the warehouse *is* the thing being read, and `InventoryIsolationIT` already asserts this.
  The plan's "empty page" wording is corrected.
- **Removed:** the old `balancesFor` / `toBalanceView` and the now-unused
  `findByWarehouseIdAndProductId`.
- **Tests:**
  - `StockOnHandListIT` (3, raw-SQL balances): the walk at `limit=2` with a batch-tracked product,
    an emptied row and another warehouse; `includeEmpty`; `productId` and `batchId` filters; a page
    of 3 costs the same statements as a page of 1.
  - `InventoryApiIT`'s six balance reads moved to `items`.
- **Mutation-checked:** dropping the empty-row filter fails two tests.

### 19e. Idempotency on master-data creates (handoff item 6 / Q-B03)

- These creates accept an **optional** `Idempotency-Key`: products, categories, customers,
  suppliers, branches, warehouses, users, roles, accounts, fiscal years, batches, UoMs, tax codes,
  customer/supplier addresses and contacts, customer interactions, UoM conversions. (Recurring
  templates already require one.) Without the header: exactly today's behaviour.
- With it: through the existing `IdempotencyGuard.execute`, key scoped by caller
  (`currentUser.id() + ":" + key`, as the guard's javadoc requires), endpoint names like
  `catalog.product.create`. A replay returns the stored 201 and body; the controller rebuilds
  `Location` from the replayed body's `id`. Same key with a different body →
  `COMMON.IDEMPOTENCY_KEY_CONFLICT` (409), as for documents.
- **Rule 13's tag, stated honestly** (a `CLAUDE.md` edit — outside this chat's `core/` + `docs/core/`
  lane, so only with the owner's word): document writes *require* the key; master-data creates
  *accept* it; master-data updates are protected by `If-Match` instead (a replayed `PUT` answers
  412, it cannot apply twice); archive/activate/close/reopen are state transitions a replay cannot
  double-apply. Proposed tag: `[test]` for the first two, with the reasoning for the rest.
- Out of this slice: organizations and role assignments — neither is in the handoff's list; say if
  you want them.

**19e done 2026-09-28.**
- **Scope:** all twenty master-data creates accept an optional `Idempotency-Key`: the eighteen
  listed, plus recurring-order templates. The line above saying templates "already require one" was
  wrong: only `prepareDrafts` does, so template create is included too. Organizations and role
  assignments are left out (open question 8, unanswered).
- **Mechanism:** one default method, `IdempotencyGuard.executeOptional`. No key → the create runs
  exactly as before. With a key → `execute`, scoped by caller (`callerId + ":" + key`).
- **Per module:** each service gained a keyed `create` overload delegating to the unchanged one in
  the same transaction. The six child-resource services (addresses, contacts, interactions, UoM
  conversions) gained an `AuthorizationService` for the caller id. Their stored request includes the
  parent id, so the same key sent for a different parent is a conflict. The user create takes a
  view mapper, so the stored response is the password-free `UserView`; the request, password
  included, is only ever hashed (SHA-256).
- **Spec:** the header is optional and documented as optional. The E4 bytecode rule keeps it apart
  from the 25 document writes that require one.
- **Tests:** `MasterDataIdempotencyIT` (4). Table-driven over all twenty: replay → same id and 201;
  same key with a changed body → 409 `COMMON.IDEMPOTENCY_KEY_CONFLICT`. Plus one row after a
  replay, no key = unchanged (a second create is still `CODE_TAKEN`), and keys scoped per caller.
- **Mutation-checked:** a controller ignoring the header fails with the exact 409 this removes.
- **Rule 13 in `CLAUDE.md` is not edited** (open question 5 is unanswered; outside this lane).
  Suggested wording when you agree: `[test] Every state-changing endpoint is safe to retry` —
  document writes *require* `Idempotency-Key`, master-data creates *accept* it, master-data updates
  are guarded by `If-Match`, and lifecycle transitions cannot apply twice.

### 19f. Decisions (handoff item 7) — decided and built 2026-09-28

The owner's instruction (2026-09-28): decide these from the business and from how established
systems solve them, and build the result. What was decided, and why:

**19f.1 Money and quantities are JSON strings — built.** Every `BigDecimal` is written as a plain
string (`"375.0000"`, never `"3.75E+2"`) by one Jackson setting (`DecimalJsonConfig`), and the
OpenAPI schema says `type: string, format: decimal` with its pattern (`RecordSchemaConverter`).
Requests accept either a string or a number. *Why:* this is what ledger and payment APIs do
(PayPal amounts, OData decimals); a browser parses a JSON number into a double and loses digits
before any code sees them. With one unbuilt client it cost one slice; later it would be a
breaking change. Tests: `DecimalJsonIT` (19-digit exactness, plain notation, both input forms);
`OpenApiContractIT.decimalsAreStrings` (no schema anywhere is a JSON number); `OpenApiTruthIT`
checks real responses against it. Test JSON reads moved from `decimalValue()` to `asDecimal()`.

**19f.2 Refresh-token retry grace window — built, 30 seconds.** Plan 02 was written for field
staff on phones; on Bangladeshi mobile data a refresh whose response is lost used to read as token
theft and sign the user out, and so did two browser tabs refreshing at once. Now a spent token is
still honoured when it was **rotated** (not revoked) within `oakebase.security.jwt.refresh-reuse-grace`
(`PT30S`, `PT0S` restores the strict rule), from the **same device**, and its successor is **still
unused and live**. The last condition keeps theft detection: a replay after the real client has
used its successor still revokes the family, and so does anything after logout. Each accepted
retry issues a new branch token and is audited (`IDENTITY.REFRESH_RETRY_ACCEPTED`). Industry
precedent: Auth0's refresh-token reuse interval, Okta's rotation grace period (30 s default).
Tests: `RefreshTokenIT` "grace" (lost response, two tabs, other device, after logout, audited);
`RefreshRaceIT` (two simultaneous refreshes both carry on, one claim; outside the window the
family goes). Mutation-checked: dropping the successor-unused condition fails three tests.

**19f.3 Warehouse staff work inside their warehouse — built.** Before: every sales/purchasing
read demanded `READ` at the organization, so a counter cashier or storekeeper holding `SELL` or
`RECEIVE` at their own warehouse could do nothing without also seeing every branch's documents —
contradicting the permissions' own javadoc ("a storekeeper is not an accountant"). SAP (plant
authorization) and Odoo (warehouse-restricted users) scope logistics documents by site. Now:

| Document | Readable with `READ` at |
|---|---|
| sales order, delivery, goods receipt, direct purchase | the organization **or the document's warehouse** |
| purchase order (names no warehouse) | the organization **or any warehouse of its organization** — the storekeeper must open it to receive against it |
| sales invoice, customer receipt, supplier invoice, supplier payment, statements, prices, templates | the organization only — money documents are the office's |

- Lists of sales orders, deliveries, goods receipts and direct purchases take `?warehouseId=`;
  with it, `READ` at that warehouse is enough; without it, the organization's (else an empty page,
  rule 16 as before). The web app passes the warehouse the user works in.
- Quick sale needs `READ` + `SELL` at its warehouse (`RECEIVE` at the organization still, when it
  takes payment); its invoice step no longer asks for organization `READ` — it bills the delivery
  the same call just made (`SalesInvoiceService.doRecordOwnDelivery`). A staged invoice is still
  office work and still needs organization `READ`.
- No new index: `V15`'s rule — a filter earns its own index when measured hot — stands.
- Tests: `WarehouseScopedReadIT` (cashier sells, delivers and lists at MAIN, 404 at COLD with the
  same code as a random id, invoices hidden; storekeeper opens a PO, receives, sees only MAIN's
  receipts; a warehouse grant opens nothing in another organization). Two isolation tests that
  pinned the old rule were re-aimed at the case the rule still forbids (another warehouse; another
  organization).

**Rule 13 (open question 5) — edited.** `CLAUDE.md` rule 13 now reads "Every state-changing
endpoint is safe to retry", with the four mechanisms, and is tagged `[test]`.

**Organizations and role assignments (open question 8) — built.** Both creates accept an optional
`Idempotency-Key` like the other master-data creates; `MasterDataIdempotencyIT` covers them.

1. **Money and quantities as JSON strings? (Q-B06)** Today `BigDecimal` is written as a JSON number
   (`375.0000`). A JavaScript number is exact only to ~15–16 significant digits; `NUMERIC(19,4)`
   holds 19. A taka amount of 1 000 000 000 000.0000 (16 digits) is already at the edge.
   - *Strings* (`"375.0000"`): exact for any value, the spec says `type: string, format: decimal`;
     every client parses them (the web app already uses a decimal library, it never does money
     arithmetic in floats). A breaking change for every money and quantity field — cheap now with
     one client, expensive later.
   - *Numbers* (today): nothing to do; wrong only past ~10¹¹ taka with four decimals, which no SME
     here reaches; a silent loss if one ever does.
   - Recommendation: **strings, now**, as a Jackson setting for `BigDecimal` only plus the
     matching schema customizer — one slice, before the web app has built many screens.
2. **Refresh grace window (Q-B09).** Only needed when the web app runs more than one instance.
   Recommendation: not now; it stays in `docs/core/BACKLOG.md` → identity.
3. **`SALES.READ` at organization scope before any order command.** `SalesOrderService.
   requireReadVisible` requires organization-scope `SALES.READ` before checking `SELL` at the
   order's warehouse — so a warehouse cashier must be able to read *every* order in the organization
   to confirm one in their own warehouse. `purchasing` is **mixed**: purchase-order reads check
   organization scope, while goods-receipt and direct-purchase reads check the warehouse
   (`GoodsReceiptService:328`, `DirectPurchaseService:215`). Recommendation: a document is readable
   with `READ` at its organization **or** its warehouse, in both modules, so warehouse staff work
   inside their warehouse only. That is a rule-12 change to decide, not to slip in.

## Out of scope

- Search on anything but products, customers and suppliers; ranking, fuzzy or accent-insensitive
  matching (`unaccent` is available if Bangla/English transliteration ever needs it).
- Printed-document snapshots of names (19a's names are current, for display).
- Sorting lists by anything but their documented order.
- Item 7's changes until the owner answers.
- Anything in `web/` or `docs/web/`.

## Schema

19c only — `V16__search_indexes.sql` (V15 is taken by 18e's list indexes; the number moves if 18e
adds none):

```sql
CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE INDEX product_code_search_idx  ON catalog.product   (organization_id, lower(code) text_pattern_ops);
CREATE INDEX product_name_search_idx  ON catalog.product   USING gin (lower(name) gin_trgm_ops);
CREATE INDEX customer_code_search_idx ON customer.customer (organization_id, lower(code) text_pattern_ops);
CREATE INDEX customer_name_search_idx ON customer.customer USING gin (lower(name) gin_trgm_ops);
CREATE INDEX supplier_code_search_idx ON supplier.supplier (organization_id, lower(code) text_pattern_ops);
CREATE INDEX supplier_name_search_idx ON supplier.supplier USING gin (lower(name) gin_trgm_ops);
```

No table changes anywhere in this plan.

## API surface

| Endpoint | Change |
|---|---|
| Document `GET`s and lists (sales, purchasing, journal, movements, assignments, due deliveries) | + `*Code`/`*Name` fields (19b) |
| `GET /api/v1/products`, `/customers`, `/suppliers` | + `?q=` (19c) |
| `GET /api/v1/inventory/balances` | `productId` optional; without it a cursor page (19d) |
| Master-data `POST` creates listed in 19e | + optional `Idempotency-Key` (19e) |

**Error codes:** none new. `q` too long → `COMMON.VALIDATION_FAILED`; key reuse →
`COMMON.IDEMPOTENCY_KEY_CONFLICT`; a cursor from another search → `COMMON.INVALID_CURSOR` only if its
tag differs (same list, same tag — the cursor stays valid but continues from its key).

## Files (by path)

- 19a: `catalog/api/query/ProductQuery.java`, `catalog/api/query/UomQuery.java` (new),
  `catalog/api/view/{Product,Uom}Summary.java` (new), their `internal/service` implementations and
  repositories; same pattern in `customer/`, `supplier/`, `organization/` (`WarehouseQuery`,
  `BranchQuery`).
- 19b: `sales/internal/web/view/*Response.java`, `purchasing/internal/web/response/*Response.java`,
  the `toResponse` methods in `sales/internal/service/*` and `purchasing/internal/service/*`;
  `accounting/api/view/JournalLineView.java` + `LedgerReadService`; `identity/internal/web/view/
  AssignmentView.java` + its service; `inventory/internal/web/view/StockMovementResponse.java` (new)
  + `InventoryController`.
- 19c: `catalog/internal/{web,service,persistence}/Product*`, `customer/internal/.../Customer*`,
  `supplier/internal/.../Supplier*`; `db/migration/V16__search_indexes.sql`.
- 19d: `inventory/internal/web/InventoryController.java`, `inventory/internal/service/
  InventoryService.java`, `inventory/internal/persistence/StockBalanceRepository.java`,
  `inventory/internal/web/view/StockBalanceResponse.java` (new).
- 19e: each listed module's create controller/service method; `CLAUDE.md` rule 13 (owner's word).
- `docs/core/PROGRESS.md`, this plan; `docs/core/api/*-catalog.md` regenerated if anything changes.

## Tests (and which of the nine they touch)

- 19a: `*PublishedApiIT` per module — raw-SQL-seeded rows, `summariesOf` returns code and name,
  ignores unknown ids, empty input costs no query (`CLAUDE.md`: every `api/query` method).
- 19b: a query-count test (the `Statistics` pattern `ListScopeQueryCountIT` already uses): a
  50-order page and a 1-order page issue the same number of statements. Each module's existing API
  test asserts the new fields on one document.
- 19c: seeded list tests — code prefix, name contains, case-insensitivity, a `%` in `q` matching a
  literal `%`, paging through a filtered list of 5 at `limit=2`, `q` + `stage` together, blank `q`.
  `EXPLAIN` from the table above repeated as a note, not a test.
- 19d: seeded warehouse with tracked and untracked products — walks every row once in
  `(product, batch)` order, empty rows hidden then shown, another warehouse's rows never appear,
  out-of-scope warehouse → empty (rule 16 pattern of every list).
- 19e: `MasterDataIdempotencyIT`, table-driven over the listed creates — same key twice → same id,
  one row, 201 both times; same key, different body → 409; no key → two creates as today.
- Touches Test 5 (idempotency) for master data and Test 6 (isolation) for the warehouse stock list;
  no other of the nine changes.

## How the human verifies it by hand

```bash
# 19b — a document names what it references
curl -s -H "Authorization: Bearer $T" ".../api/v1/sales-orders/$SO" | jq '{customerCode, customerName, lines: [.lines[] | {productCode, productName, uomCode}]}'
# 19c — search
curl -s -H "Authorization: Bearer $T" ".../api/v1/products?organizationId=$ORG&q=mil" | jq '[.items[].name]'   # names containing "mil", codes starting "MIL"
# 19d — what is in this warehouse
curl -s -H "Authorization: Bearer $T" ".../api/v1/inventory/balances?warehouseId=$WH&limit=2" | jq '{items: [.items[] | {productCode, quantityOnHand}], nextCursor}'
# 19e — a retried create replays
K=$(uuidgen)
curl -s -X POST .../api/v1/categories -H "Idempotency-Key: $K" -H 'Content-Type: application/json' -d '{"organizationId":"'$ORG'","code":"DAIRY","name":"Dairy"}' | jq .id
curl -s -X POST .../api/v1/categories -H "Idempotency-Key: $K" -H 'Content-Type: application/json' -d '{"organizationId":"'$ORG'","code":"DAIRY","name":"Dairy"}' | jq .id   # same id, not 409
psql -c "select count(*) from catalog.category where code = 'DAIRY'"   # 1
```

## Order of work (owner to confirm)

The handoff's suggestion, adjusted for one dependency — 18e needs 19a's lookups to carry names
from the start:

1. **18f** (OpenAPI truth) and **18g** (`/me` organization) — they unblock the web foundations.
2. **18d** — existing cursor lists move to the envelope.
3. **19a** — published batch lookups (small; nothing visible changes).
4. **18e** — the eight new document lists, names built in.
5. **19b** — names on the existing document detail responses.
6. **19c**, **19d**, **19e**.
7. **18h** (`make demo`) — last, so the demo data exercises every list.

Item 7 (19f) answers can land anywhere; the money-as-strings one is cheapest before 5.

## Open questions — all answered 2026-09-28

1. **Order of work** — confirmed and followed.
2. **Money/quantities as strings** — yes, built (19f.1).
3. **Warehouse-scoped document reads** — yes, built (19f.3), purchase orders via any warehouse of
   their organization, money documents organization-only.
4. **Refresh grace window** — yes, built (19f.2); the original "not now" underrated the phone case
   plan 02 was written for.
5. **`CLAUDE.md` rule 13** — edited.
6. **Customer search on phone too?** — no. The exact phone lookup already exists
   (`GET /customers/lookup?organizationId=&phone=`); the web app sends a digits-only query there and anything else to
   `q`. One box, two precise reads, no ambiguity between "017" the phone prefix and a code.
7. **Per-module `*Summary` records** — kept per module (built in 19a).
8. **Organizations and role assignments in 19e** — in, built.
9. **Stock list order** — kept `(product, batch)`. Sorting by product code would need a join into
   `catalog`'s tables (rule 4); a warehouse screen finds a product with the product search (19c)
   and `productId`, and pages through the rest.
