# Plan 18 — backend readiness for the frontend

Status: **approved 2026-09-26** (owner). Section C changed by the owner's answer: the chart is
created **automatically**, not by an endpoint — see C. **Amended 2026-09-27, amendment awaiting
approved by the owner 2026-09-27:** section E grows to cover the web audit's OpenAPI findings (handoff item 1), and a new
section G adds the caller's organization to `/me` (handoff item 2). Slice order approved as plan 19 proposes.

## Slices

Too big for one sitting, so it lands in six reviewable slices, in this order:

| Slice | Content | State |
|---|---|---|
| 18a | `Cursor`/`CursorPage`, `COMMON.INVALID_CURSOR`; products, categories, UoMs, tax codes paged | **done 2026-09-26** |
| 18b | C — chart + current fiscal year created with the organization; start-up backfill | **done 2026-09-26** |
| 18c | A — remaining master lists (customers, interactions, suppliers, batches, accounts, roles, recurring templates, users) | **done 2026-09-26** |
| 18d | A — existing cursor endpoints move to the envelope (sales/purchase orders, movements, reservations, audit log) | **done 2026-09-27** |
| 18e-1 | B — sales: deliveries, sales invoices, customer receipts; batch paid-amount read; list indexes | **done 2026-09-27** |
| 18e-2 | B — purchasing: goods receipts, supplier invoices, supplier payments, direct purchases | **done 2026-09-27** |
| 18e-3 | B — journal entries | **done 2026-09-27** |
| 18f | E — OpenAPI that tells the truth: springdoc upgrade, ids/tags, nullability, real statuses, error schema, required headers (amended 2026-09-27) | **done 2026-09-27** |
| 18g | G — `/me` names the caller's organization (added 2026-09-27) | **done 2026-09-27** |
| 18h | D — `make demo` | **done 2026-09-28** |

18a notes: UoMs and tax codes are global (no organization), so their cursor walks the whole
catalog; `Cursor.key(value, Code::of)` turns a key its value type refuses into `INVALID_CURSOR`
rather than a 500. Tests: `CursorTest` (6, unit), `CatalogApiIT$Paging` (5 — the 120-row walk with
an insert between pages, per-list walks, foreign/garbled cursor → 400), `CatalogIsolationIT` list
assertion moved to the envelope. Mutation-checked: `p.id >= :id` in `pageAfter` fails the walk.

18b notes: the template is `accounting/internal/domain/StandardChart` (29 accounts: 5 roots, 2
sub-headings, 22 postable — one per `AccountRole`; the two contra accounts, Accumulated
Depreciation and Drawings, carry the opposite normal side). `DefaultChartService.provision` joins
the creating transaction; `accounting/internal/listener/DefaultChartListener` holds both the
`BEFORE_COMMIT` handler and the start-up backfill (one transaction per organization). The plan's
file list named one class for both; the handler sits in `internal/listener` per guide §1 instead.
Tests: `StandardChartTest` (3), `FiscalYearRulesTest.startContaining`, `DefaultChartIT` (5 — HTTP
create gets every role + the current year; a quick sale posts straight away; a failed commit leaves
no organization and no accounts; backfill charts a bare organization, skips a hand-built one and an
archived one, and is idempotent; the V3 organization is charted), `PublishedApiIT`
(`activeOrganizationIds`). Mutation-checked: `provision` in `REQUIRES_NEW` fails 3 of the 5.

18c notes: sort keys — customers, suppliers, accounts, roles `(code, id)`; users `(username, id)`;
interactions `(occurredAt, id)` newest first; recurring templates `(createdAt, id)` newest first;
batches `(expiry, id)` soonest first with no expiry sorting last (as 9999-12-31). Existing filters
(`stage`, `status`, `includeInactive`) page within themselves. Roles and recurring templates page
ids first and then load the page with its collection in one query — paging a fetch join would page
in memory, and loading lazily would be an N+1. Temporal keys use separate first-page/next-page
queries: Postgres cannot type a null timestamp parameter in `:after is null or …` (found by the
tests). `UserService.MAX_PAGE_SIZE` is gone — `Cursor` owns the 50/200 rule. Tests:
`MasterListPagingIT` (9, raw-SQL seeded, every walk at `limit=2`; the interactions tie straddles a
page boundary), the existing list assertions moved to the envelope. Mutation-checked: interactions
`i.id > :afterId` and batches `b.id >= :afterId` each fail their walk.

**Not paged, deliberately (owner to confirm):** lists bounded by their parent or by nature stay
plain arrays — a customer's/supplier's addresses and contacts, a product's variants and UoM
conversions, a user's assignments, my sessions, fiscal years, organizations, an organization's
branches and warehouses — and so do reports (trial balance, statements, entries for a document, due
deliveries, price history). `GET /inventory/balances?warehouseId=` is the one that can grow large
(one row per product in the warehouse); it is left for 18d with the other stock reads.

18f notes:
- **Upgrade:** springdoc 2.8.6 → 3.1.1, diffed alone first. Same 175 operations and 153 schemas; the
  upgrade only *added* request-side facts (`@NotBlank` → required, `@Positive` →
  `exclusiveMinimum`, `@Email` → `format: email`).
- **Nullability:** `platform/internal/config/RecordSchemaConverter` (a swagger `ModelConverter`).
  Response records list every component as required; `@Nullable` components allow null.
  `.request` packages and `shared` value types keep Bean Validation's required list. A record
  with `@JsonInclude(NON_EMPTY)` (`ErrorResponse`) has its omittable components optional instead.
  139 components annotated. 108 came from nullable columns and 23 from reading the code. The
  truth test found 8 more that neither approach saw: six `batchId`s, where the `NIL_BATCH` sentinel
  is sent as `null`, and the audit log's `Page`, a second record of the same simple name.
- **Everything else:** `platform/internal/config/OpenApiContract` derives operationIds from the
  route (`postSalesOrdersByIdConfirm`, 175 unique), sets one module tag per operation, registers
  `ErrorResponse` (+ `ErrorDetail`, renamed from the vague `Detail`), and adds the error set to every
  operation: 412 where `If-Match` is taken, 428 where `If-Match` or `Idempotency-Key` is required.
- **Annotations:** `@ResponseStatus` on 51 handlers (21 `created()`, 13 `noContent()`, 17
  idempotent writes answering 201). `@Parameter(required = true)` on 17 `If-Match` and 25
  `Idempotency-Key` parameters; `PriceController.set` keeps an optional `If-Match` on purpose
  (`ETag.optional` — a first price has no version).
- **Also:** `/v3/api-docs.yaml` permitted; the `OpenApiConfig` description corrected.
- **Tests:**
  - `OpenApiContractRulesTest` (3, unit): bytecode rules for statuses and required headers, both
    directions, plus a guard that the handler filter is not empty.
  - `OpenApiContractIT` (7): the document itself, including the 25-row idempotent-status table.
  - `OpenApiTruthIT` (1): 38 reads, a quick sale and two errors walked against the spec.
- **Mutation-checked:** removing one `@ResponseStatus`, one `@Parameter` and one `@Nullable` each
  fails its test.

18g notes: `MeView.organization` (`{id, code, name}`, `@Nullable` — null for a customer principal)
from `UserService.ownOrganizationId()`, which takes no id so it can only answer about the caller,
then the published `OrganizationQuery.findById`. `CurrentUser` unchanged. Tests went into
`IdentityApiIT`'s existing `/me` class rather than a new `MeApiIT`: a warehouse-only storekeeper
gets their organization in `/me` while `GET /organizations` is empty for them; a super admin gets
their own account's organization.

18d notes: sales orders, purchase orders, stock movements, reservations and the audit log now take
`?cursor=` and return `{items, nextCursor}`. The old two-part cursors (`cursorOccurredAt` +
`cursorId`, `cursorCreatedAt`, an audit-log `cursor` that was a bare id) and their five page records
(`SalesOrderPage`, `PurchaseOrderPage`, `MovementPage`, `ReservationPage`, two `Page`s) are gone. The
keyset queries are unchanged; only the edges moved: an opaque tagged cursor in, `CursorPage` out,
and the 50/200 limit rule from `Cursor` (the lists had their own clamps, and `AuditLogQuery.MAX_PAGE_SIZE`
went with them). An old `cursorOccurredAt` parameter is now ignored, not an error — there were no
clients. `GET /inventory/balances` is unchanged: with its required `productId` it is one product's
batch rows, bounded; the warehouse-wide page is plan 19d. Tests: the five lists' existing walks and
envelope reads moved to `items`/`nextCursor` (`SalesOrderApiIT`, `PurchasingApiIT`, `InventoryApiIT`,
`ReservationPublishedApiIT`, `AuditLogApiIT`); new `SalesOrderApiIT.listRefusesAForeignOrGarbledCursor`;
`OpenApiTruthIT` now walks all five against the spec.

18e-1 notes:
- **Lists:** `GET /deliveries` (filters `branchId`, `customerId`, `salesOrderId`, `from`, `to`),
  `GET /sales-invoices` and `GET /customer-receipts` (`branchId`, `customerId`, `from`, `to`).
  Newest first by `(occurred_at, id)`; `from`/`to` inclusive, like the movement list. Each page is
  two steps: a keyset id page, then the documents with their lines in one query.
- **Keyset SQL:** a new `platform/api/jdbc/DocumentKeyset` builds the id page from only the filters
  actually given — no `? IS NULL OR` (Postgres cannot type a null timestamp there, and the index
  cannot use it). Values are bound; identifiers come from code and are pattern-checked.
- **Names built in, detail and list alike:** delivery (`branchCode`, `warehouseCode`,
  `customerCode`/`Name`; lines `productCode`/`Name`, `uomCode`), sales invoice (`branchCode`,
  `customerCode`/`Name`; lines gained `productId` + `productCode`/`Name`, through their delivery
  line), customer receipt (`branchCode`, `customerCode`/`Name`). Resolved by `SalesLabels`, one 19a
  lookup per referenced type per response or page. So plan 19b's work for these three documents is
  done here; 19b keeps the rest.
- **Batch ledger reads:** two new published methods on `LedgerQuery`. `amountsPaid(type, ids)`
  gives payment status for a page, and the single-invoice status now delegates to it, so every
  existing payment test exercises the new SQL. `paidDocuments(type, ids)` gives a receipt's paid
  document, replacing two ledger queries per receipt.
- **`V15__document_list_indexes.sql`:** `(organization_id, occurred_at DESC, id DESC)` on all ten
  document tables. That covers these lists, 18e-2/3's, and the 18d sales/purchase-order lists,
  which had none. The journal's older `(organization_id, occurred_at)` index is dropped as a prefix
  duplicate.
- **Tests:**
  - `SalesDocumentListIT` (7): three quick sales, walked at `limit=2`; names; filters; paid /
    unpaid / part-paid status; receipts naming their invoice; out of scope = nonexistent = empty
    page; page of 3 costs the same statements as a page of 1; foreign cursor → 400.
  - `AccountingPublishedApiIT` +2, raw SQL, for the two batch reads.
  - `OpenApiTruthIT` now walks the three lists.
- **Mutation-checked:** resolving names per row fails the statement-count test.

18e-2 notes: the purchasing twin of 18e-1, same parts.
- **Lists:** `GET /goods-receipts` (filters `branchId`, `supplierId`, `purchaseOrderId`, `from`,
  `to`), and `GET /supplier-invoices`, `/supplier-payments`, `/direct-purchases` (`branchId`,
  `supplierId`, `from`, `to`).
- **Names:** `PurchasingLabels` (supplier instead of customer). Goods receipts and direct purchases
  get `branchCode`, `warehouseCode`, `supplierCode`/`Name`, and on lines `productCode`/`Name` and
  `uomCode`. Supplier invoices get `branchCode` and `supplierCode`/`Name`, and their lines gain
  `productId` + `productCode`/`Name` through their goods-receipt line. Supplier payments get
  `branchCode` and `supplierCode`/`Name`.
- **Payment status:** `PaymentStatusReader.summarizeAll` goes through `LedgerQuery.amountsPaid`.
  Purchasing's own status order is kept: UNPAID is checked first, so a zero-total document with
  nothing paid stays UNPAID. Sales checks PAID first; each module keeps its existing rule.
- **Paid documents:** payments read theirs through `LedgerQuery.paidDocuments`.
- **Tests:**
  - `PurchasingDocumentListIT` (6): PO → receipt → invoice of 500 part-paid 200, an unpaid direct
    purchase from a second supplier, and one paid in full; walked at `limit=1`; names; filters;
    statuses; payments naming what they paid; out of scope = nonexistent = empty; page of 2 costs
    the same statements as a page of 1.
  - `OpenApiTruthIT` now also posts a direct purchase and its payment, and walks the direct-purchase
    read plus all four lists against the spec.
- **Mutation-checked:** per-row names on direct purchases fails the statement-count test.

18e-3 notes:
- **List:** `GET /journal-entries` — every entry whichever document posted it, reversals included.
  Filters: `sourceDocType`, `accountId` (entries with at least one line on that account, as an
  `id IN (…journal_line…)` subquery), `branchId`, and `from`/`to` inclusive.
- **Keyset helper:** `DocumentKeyset` now takes a list of conditions — equality filters on any
  type, plus `idIn(subquery, value)` for the account filter. The seven existing callers are
  unchanged.
- **Account names on the published `JournalLineView`:** `accountCode` and `accountName`, one
  journal shape everywhere (list, detail, post, reverse, and what `sales`/`purchasing` receive).
  Every view is built by one mapper, `JournalViews`, with a single account query per entry or page.
  Posting pays one extra primary-key query per entry.
- **Old idempotent replays:** a journal POST response stored before this change replays without the
  two names. That affects development databases only.
- **Tests:**
  - `JournalEntryListIT` (4, raw-SQL entries): newest-first walk with account names; each filter
    alone and combined; out of scope = nonexistent = empty; a page of 4 costs the same statements
    as a page of 1.
  - `OpenApiTruthIT` walks the list.
- **Mutation-checked:** per-entry account lookup fails the statement-count test.

18h notes:
- **What it is:** `make demo` → `scripts/demo/load_demo.py` (Python 3 standard library only).
  It loads "Padma Distribution Ltd" (code `DEMO`) into a running backend through the HTTP API
  only:
  - 2 branches and 3 warehouses (one a cold room);
  - 4 units, 4 categories, 20 products (6 dairy, batch-tracked, 14 untracked) with catalog prices,
    and a crate→litre conversion;
  - 15 customers, 4 of them with their own prices; 8 suppliers;
  - opening stock (dairy by batch);
  - 3 purchase orders: received, billed and part-paid; approved and part-received; a draft;
  - 8 sales orders at every stage (draft, confirmed, part-delivered, delivered-paid,
    delivered-unpaid, cancelled, closed, and a hotel order priced by its own customer prices);
  - 3 counter sales;
  - 4 roles and 3 scoped users. The users' passwords are generated and printed at the end.
- **Rerunnable:** every create sends a deterministic `Idempotency-Key` (19e makes that possible for
  master data), and every timestamp comes from a base date and spacing saved on the first run in
  `scripts/demo/.demo-state.json` (git-ignored, mode 600, also holding the generated passwords). A
  second run replays everything; row counts across ten tables were identical before and after a
  third run.
- **Guard, corrected from the plan:** "never runs in the `prod` profile" cannot be enforced from
  outside the server. Instead the script refuses any non-localhost `OAKEBASE_URL` unless
  `DEMO_ALLOW_REMOTE=yes`.
- **Checked on a fresh throwaway database:**
  - the trial balance is exactly 0;
  - every order status is present;
  - the demo storekeeper's `/me` names DEMO, and it sees DHK-MAIN stock (RICE-5 245 = 200 opening
    + 60 received − 15 sold);
  - the hotel's invoice uses its own prices (90 and 265) and the catalog price where it has none.
- **What running it twice surfaced, in the script:** a price that already exists needs `If-Match`
  to change, so the script reads first; and timestamps must not move between runs, or the reused
  keys are (rightly) refused.

## Goal

Make V1's API something a frontend can be built on without rework: every list is listable and
paged the same way, a new company can be set up without raw SQL, and a developer can get a running
backend full of believable data with one command. Nothing in the business rules changes.

## In scope

### A. One pagination convention (spec §13.1)

- Every list endpoint returns the same envelope:
  `{ "items": [ ... ], "nextCursor": "opaque-string-or-null" }`.
- Every list endpoint accepts `?cursor=<opaque>&limit=<n>`; `limit` default 50, capped at 200.
- The cursor is opaque (base64url of the sort key + id). Clients never build or parse it.
- Default order: documents `occurredAt desc, id desc`; master data `code asc, id asc`.
- Filters are an explicit allow-list per endpoint (spec §13.1), never passed through to JPA.
- One small shared type in `platform/api/web`: `CursorPage<T>` + a cursor codec. Each module keeps
  its own query; only the envelope and the cursor format are shared.

**Existing cursor endpoints migrate to the envelope** (breaking, deliberately now — zero clients):
sales orders, purchase orders, stock movements, reservations, audit log. Users move from a size cap
to a cursor.

**Unpaged lists get the envelope:** products, categories, customers, customer interactions,
suppliers, batches, tax codes, UoMs, accounts, roles, recurring order templates.

### B. List endpoints that don't exist yet

Eight document types can today only be fetched by id. Each gets
`GET /api/v1/<documents>?organizationId=&branchId=&from=&to=&<counterparty>=&cursor=&limit=`:

| Document | Endpoint | Extra filters |
|---|---|---|
| Delivery | `GET /deliveries` | `salesOrderId`, `customerId` |
| Sales invoice | `GET /sales-invoices` | `customerId`, `paymentStatus` |
| Customer receipt | `GET /customer-receipts` | `customerId` |
| Goods receipt | `GET /goods-receipts` | `purchaseOrderId`, `supplierId` |
| Supplier invoice | `GET /supplier-invoices` | `supplierId`, `paymentStatus` |
| Supplier payment | `GET /supplier-payments` | `supplierId` |
| Direct purchase | `GET /direct-purchases` | `supplierId`, `paymentStatus` |
| Journal entry | `GET /journal-entries` | `sourceDocType`, `accountId` |

Authorization exactly like the existing single-document reads: the module's READ permission,
checked in the service at organization scope (rule 12). **Corrected 2026-09-27 (owner):** an
out-of-scope `organizationId` gets an **empty page**, not a 404 — the answer every other list gives
(18a–18d), and indistinguishable from a company with no documents, so rule 16 still holds. Each gets
the index its query actually uses.

**`paymentStatus` filter moved to the backlog (owner, 2026-09-27).** Payment status is computed from
`accounting` allocations (rule 1), so no document-table query can filter on it without reading
`accounting`'s tables (rule 4). Rows still *show* `paymentStatus` and `amountOutstanding`, computed for
the whole page with one ledger read (`LedgerQuery.amountsPaid`). `docs/core/BACKLOG.md` → sales.

### C. Company setup without raw SQL — automatic (owner, 2026-09-26)

Organization, branch, warehouse and fiscal-year endpoints already exist. The missing piece is a
chart of accounts: a fresh install has none (the reserved `V12__seed_accounting.sql` was never
written), so the first posting fails with `REQUIRED_ACCOUNT_NOT_CONFIGURED`. The owner asked whether
the chart builds itself from daily use — it cannot (every posting needs its accounts to exist
first), so it is created **automatically when a company is created**, with no setup step:

- `organization` publishes an in-process `OrganizationCreated` event (new `organization/api/event`).
  `accounting` listens (`@TransactionalEventListener(BEFORE_COMMIT)`, so the company and its chart
  commit together or not at all) and creates:
  - the standard chart — every `AccountRole` a V1 flow needs mapped (AR/AP control, inventory, GRNI,
    COGS, sales revenue, VAT in/out, bank, cash, inventory gain/loss, equity accounts);
  - the current fiscal year, from the organization's own fiscal start month.
- Idempotent (rule 14): skips an organization that already has any account / a fiscal year covering
  today. Not an invariant check (rule 2) — only setting up data.
- A start-up backfill in `accounting` does the same for every active organization that has no
  accounts yet — so the organization seeded by V3 gets its chart on the next start.
- The company can still add, rename or archive accounts afterwards; nothing is locked.
- Dependency direction stays legal: `accounting → organization` (already allowed); `organization`
  knows nothing about accounting — it only publishes.
- `V12` stays unused; the gap in version numbers is recorded.

### D. One-command demo data for developers

- `make demo` — boots against a fresh local database and loads a believable company over the real
  API (not raw SQL, so every rule runs): organization, 2 branches, 3 warehouses, default chart,
  fiscal year, ~20 products (tracked and untracked, several UoMs), ~15 customers with phones and
  prices, ~8 suppliers, opening stock, a few purchase orders/receipts, sales orders at every stage,
  and 4 users (admin, branch manager, warehouse, accountant) with scoped roles.
- Script lives in `scripts/demo/`; prints the logins at the end. Never runs in the `prod` profile.
- Deploying a shared dev server is **out of scope** (infrastructure, see below); the same command
  runs on the existing sslip.io instance by hand.

### E. OpenAPI good enough to generate a typed client from

Kept from the approved plan:

- Every operation gets a stable `operationId` and a module `tag` (a generated client's function
  names come from these — they must not change when a Java method is renamed).
- `/v3/api-docs.yaml` permitted like `/v3/api-docs` (it 401s today: `SecurityConfig` permits
  `/v3/api-docs` and `/v3/api-docs/**`, and `.yaml` matches neither).
- `OpenApiConfig`'s description corrected (it claims every write takes `Idempotency-Key`; master data
  uses `If-Match` instead).
- A test that asserts every operation has an `operationId` and a tag, so this can't drift.

**Springdoc upgrade — answered.** 2.8.6 is the Boot 3 line. `springdoc-openapi` **3.1.1** (latest,
Maven Central) is built on `spring-boot-starter-parent` **4.1.0** — the line for this project's
Boot 4.1.1 — with swagger-core 2.2.55. Move to it first, alone, and diff `/v3/api-docs` before and
after so any change the upgrade itself makes is visible, not mixed in with ours.

**Added 2026-09-27 — the web audit (609 response fields checked against a running backend)
found the spec describes types correctly but not presence, statuses, errors or headers:**

**E1. Nullability.** 96 response fields come back `null` while the spec does not say so, and no
response schema has a `required` list, so a generated client types every field optional.

- *What springdoc does, read from its 3.1.1 source, not guessed:* `SchemaUtils.fieldNullable` /
  `fieldRequired` honour any annotation named `Nullable`/`NotNull`, but only in
  `MethodParameterPojoExtractor` — request **parameters** flattened from a POJO. Response **bodies**
  are built by swagger-core's `ModelResolver`, which treats a Java field as optional and says
  nothing about null. So no configuration switch gives us "required unless nullable" on records.
- *Chosen mechanism:* **our own rule, one `OpenApiCustomizer` in `platform/internal/config`**: for
  every schema generated from a Java `record` in `com.oakebase`, every component is
  listed in `required` (Jackson writes nulls, so every component is always *present*), and a
  component is marked `nullable: true` exactly when it carries JSpecify `@Nullable`
  (`org.jspecify.annotations`, already on the classpath; a `TYPE_USE` annotation, read from
  `RecordComponent.getAnnotatedType()`). The source of truth is an annotation on the field itself,
  next to the code that can leave it null — not a list in a config class that drifts.
- *Output version:* pinned explicitly with `springdoc.api-docs.version`. **Corrected while
  implementing:** this plan assumed the output was OpenAPI 3.0 and proposed pinning 3.0; the
  running backend already served **3.1.0** (springdoc 2.8's default), and the web app's types were
  generated from it. So 3.1 is pinned instead — no version change for the one client — and a
  nullable field is written the 3.1 way: `type: [T, "null"]`, or `anyOf: [$ref, {type: "null"}]`
  for a reference. `openapi-typescript` reads both as `T | null`.
- *The work:* annotate every component that can be null with `@Nullable` — the audit's 96, which
  the test below re-derives rather than trusting the list: `ProductView.brand`, `.barcode`,
  `.categoryId`, `.taxCodeId`, `.parentProductId`, `.shelfLifeDays`, `.netWeight`, `.reorderPoint`;
  `CustomerView.creditLimit`, `.phone`, `.legalName`, `.bin`; `SupplierView.bin`, `.tin`,
  `.bankName`, …; `OrganizationView.legalName`, `.bin`; `AccountView.role`;
  `FiscalPeriodView.closedAt`, `.closedBy`; `SessionView.lastUsedAt`; `UserView.lockedUntil`;
  every `CursorPage.nextCursor`; `SalesOrderPage.nextCursorOccurredAt` (goes away in 18d).

**E2. Real success statuses.** Creates return 201 but the spec says 200; empty bodies return 204.

- Every controller method whose success is not 200 carries `@ResponseStatus` with the status it
  really returns — the one annotation springdoc reads for the response code. Harmless at runtime:
  the `ResponseEntity` the method returns already sets the same status.
- Three sources of non-200, three guards so the annotation cannot drift from the behaviour:
  `ResponseEntity.created(...)` (21 call sites) → `CREATED`, `noContent()` (13) → `NO_CONTENT`: an
  **ArchUnit rule** fails the build when a controller method calls either without the matching
  annotation (call sites are visible in bytecode). The 25 idempotent document writes pass their
  status as a literal into `IdempotencyGuard.execute(..., 201 | 200, ...)` inside the service,
  which bytecode rules cannot see — for those the contract test holds a table of each operation's
  first-run status, and each module's existing API test already asserts the runtime status.

**E3. Error responses.** Not described at all today.

- `ErrorResponse` (`platform/internal/web`) becomes a named component schema, and the same
  customizer adds it as the body of every operation's error responses: 400, 401, 403, 404, 409,
  422, 429, 500, 503 on every operation (`GlobalExceptionHandler` can produce each of these for any
  request — 503 from its pessimistic-lock handler); plus **412 and 428** on the operations that take
  `If-Match` or a required `Idempotency-Key`, the only ones that can answer them. One global
  customizer, no per-controller annotations.

**E4. Required headers.** `If-Match` (17 master-data `PUT`s calling `ETag.require`) and
`Idempotency-Key` (27 `IdempotencyKey.require` call sites) are documented as optional.

- Their `@RequestHeader(required = false)` **stays** — making it `true` would turn today's 428
  `COMMON.PRECONDITION_REQUIRED` / `COMMON.IDEMPOTENCY_KEY_REQUIRED` into Spring's generic 400.
- The header parameter gains `@Parameter(required = true)` — spec only. An **ArchUnit rule** keeps
  it honest both ways: a controller method calls `ETag.require` ⇔ its `If-Match` parameter is
  `@Parameter(required = true)`; same for `IdempotencyKey.require` and `Idempotency-Key`. (After
  plan 19's master-data idempotency, a create takes an *optional* key — the rule is what keeps
  those two cases apart.)

**E5. The truth test.** Assertions on a spec prove the spec says what we wrote, not that it
matches the server. So besides the per-example checks, one test compares the two: it seeds rows
with every optional field empty (raw SQL), calls each read endpoint once, and walks the JSON — any
`null` value must be `nullable` in the spec, any spec-`required` field must be present. That is the
check the web audit ran by hand, made permanent.

### G. `/me` names the caller's organization (added 2026-09-27, handoff item 2 / web Q-B01)

`GET /organizations` lists only organizations where the caller holds `ORGANIZATION.READ` at
organization scope (`OrganizationService.findAll`). A storekeeper or cashier whose grants are all
at one warehouse gets an **empty list**, and `/me` does not say which organization they belong to —
the web app has no organization id to put in any request for them.

- `MeView` gains `organization: { id, code, name }` — the account's own organization
  (`identity.account.organization_id`), for a super admin too. Code and name from the published
  `OrganizationQuery.findById`. **No permission check**: it is the caller's own organization, and
  naming it reveals nothing the caller's grants do not already imply.
- **Read inside `identity`, not by widening `CurrentUser`.** `CurrentUser` is the platform contract
  every module's authorization goes through, rebuilt per request from the token; adding an
  organization means a new token claim or a database read on every request, for one endpoint.
  `MeController` is in `identity`, which owns the account, so it asks an `identity` service for the
  account's organization id — one indexed primary-key read on `/me` only.
- `organization` is **nullable**: a `CUSTOMER` principal (`PrincipalType.CUSTOMER`) has no staff
  account and no organization. Annotated `@Nullable` per E1.
- Tests: `MeApiIT` — a user whose only grant is warehouse-scoped gets their organization in `/me`
  (and `GET /organizations` is still empty for them — the reason this exists); a super admin gets
  their account's organization.
- By hand: create a warehouse-only user (curl below), sign in as them, `GET /api/v1/me` →
  `.organization.code` present.

## Out of scope

- Any business-rule change. VAT, manufacturing (both parked).
- Full-text search. Lists filter on exact fields only.
- Sorting other than the default per endpoint.
- Deploying or hosting a shared dev server, TLS, domains — the owner's infrastructure.
- Reports, dashboards, totals endpoints.
- The frontend itself — `docs/web/plans/01-scaffold.md`.

## Schema

No new tables. New indexes only, one per new list query, e.g.
`CREATE INDEX delivery_org_occurred_idx ON sales.delivery (organization_id, occurred_at DESC, id DESC);`
— one per document table in B, added to the owning module's migration (edit-in-place pre-production,
as the existing migrations have been).

## Error codes

- `COMMON.INVALID_CURSOR` (400) — a cursor that doesn't decode, or came from another endpoint.

## Files (by area)

- `platform/api/web/CursorPage.java`, `platform/api/web/Cursor.java` (+ codec), `CommonError`.
- Each module's `internal/web/*Controller.java` and `internal/service/*Service.java` for the lists in
  A and B; each module's `internal/persistence/*Repository.java` for the queries.
- `organization/api/event/OrganizationCreated.java`; `OrganizationService` publishes it.
- `accounting/internal/service/DefaultChartService.java` (listener + start-up backfill).
- `platform/internal/config/OpenApiConfig.java` (+ the nullability/error/header customizer, in the
  same package); `SecurityConfig` (yaml path); `core/pom.xml` (springdoc 3.1.1);
  `application.yaml` (`springdoc.api-docs.version`); `@Nullable` on the view records' nullable
  components across every module's `api/view`, `internal/web/view`, `internal/web/response`;
  `@ResponseStatus` / `@Parameter(required = true)` on the controller methods named in E2/E4.
- `identity/internal/web/MeController.java` (G), and the `identity` service it reads the account's
  organization from.
- `scripts/demo/*`, `Makefile` (`demo` target).
- Migrations: indexes. Catalogs regenerated.

## Tests

- A shared cursor test: walking every page of a 120-row list returns each row exactly once, in
  order, with a stable cursor across an insert between pages.
- Per new list endpoint: filters work, raw-SQL-seeded (CLAUDE.md rule), out-of-scope org → 404
  identical to a nonexistent one (Test 6 / rule 16).
- Every migrated endpoint's existing tests updated to the envelope.
- Default chart: creating an organization over HTTP gives it every required role and a current
  fiscal year; a sale posts straight away; a rolled-back organization leaves no accounts behind;
  the backfill skips an organization that already has accounts.
- OpenAPI tests (E): `OpenApiContractIT` — every operation has `operationId` + tag;
  `ProductView.brand` nullable and `ProductView.id` required; `POST /api/v1/categories` documents
  `201`; every operation's 4xx responses reference `ErrorResponse`; `PUT /api/v1/products/{id}` has
  a required `If-Match`; `POST /api/v1/sales-orders` a required `Idempotency-Key`; the idempotent
  writes' documented statuses match the table. `OpenApiTruthIT` — E5. Two ArchUnit rules in
  `ModuleBoundaryTest` (E2, E4).
- `/me` (G): `MeApiIT`, two cases above.
- Touches Test 6 (isolation) for eight new endpoints; no other of the nine changes.

## How the human verifies it by hand

```bash
make demo                                   # prints logins
curl ".../api/v1/deliveries?organizationId=$ORG&limit=2"      # items + nextCursor
curl ".../api/v1/deliveries?organizationId=$ORG&limit=2&cursor=<nextCursor>"   # next 2
curl -X POST .../api/v1/organizations -d '{...}'   # then GET .../accounts?organizationId=<new> → full chart
open http://localhost:8080/swagger-ui.html  # every operation grouped by module, named
# E — the spec tells the truth
curl -s localhost:8080/v3/api-docs | jq '.components.schemas.ProductView | {required, brand: .properties.brand}'
#   → "id" in required; brand has "nullable": true
curl -s localhost:8080/v3/api-docs | jq '.paths["/api/v1/categories"].post.responses | keys'
#   → ["201","400","401","403","404","409","422","429","500","503"]
curl -s localhost:8080/v3/api-docs | jq '.paths["/api/v1/products/{id}"].put.parameters[] | select(.name=="If-Match")'
#   → "required": true
curl -s -o /dev/null -w '%{http_code}\n' localhost:8080/v3/api-docs.yaml   # → 200
# G — a warehouse-only user learns their organization
#   (as admin: create a user, a role holding INVENTORY.READ, assign it at warehouse scope)
curl -s -H "Authorization: Bearer $WAREHOUSE_USER" localhost:8080/api/v1/organizations   # → []
curl -s -H "Authorization: Bearer $WAREHOUSE_USER" localhost:8080/api/v1/me | jq .organization
#   → {"id":"…","code":"MAIN","name":"…"}
```

## Open questions

- ~~Chart of accounts~~ — owner answered: created automatically with the company (C, done).
- **Slice order after the 2026-09-27 amendment** — see plan 19, "Order of work". The handoff
  suggests 18f + 18g before 18d.
- **E3's error set on every operation** lists statuses a given operation may never produce (a
  `GET` never returns 409). Accurate per operation would need per-controller annotations, which
  the handoff ruled unnecessary. Recommendation: the global set as written; it over-describes,
  never under-describes.
