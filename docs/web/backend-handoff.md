# Backend fixes the web app needs — prompt for the backend session

Copy everything between the two lines into the backend Claude session.

---

You are the backend engineer for Oakebase (`core/`). The web frontend (`web/`, a separate chat) did a
full audit of the backend API on 2026-09-27 and found gaps it cannot work around safely. Your job is
to fix them in the backend, following this repository's process exactly.

## Process — read first, it overrides everything below

1. Read `CLAUDE.md`, `docs/core/PROGRESS.md`, and `docs/core/plans/18-frontend-readiness.md`.
2. **Plan first, then stop for my approval.** Items 1 and 2 below fit core plan 18's slice **18f**
   ("OpenAPI polish") and a new small slice; items 3–7 need a new plan
   `docs/core/plans/19-frontend-contract-gaps.md` (or the next free number). Write the plan(s)
   using the plan template in `CLAUDE.md` (goal, in/out of scope, DDL, API surface, error codes,
   every file by path, tests, how I verify by hand with curl, open questions) and **stop**.
3. One reviewable slice at a time; after each: what changed, how I verify it by hand, what is next.
4. Never commit unless I say so; no AI attribution in commits.
5. **Stay in your lane:** edit only `core/` and `docs/core/`. Never edit `web/` or `docs/web/`.
6. Finish plan 18's remaining slices (18d, 18e) in their planned order — the web app waits for them
   too (see item 8). Ask me where items 1–7 fit in that order; my suggestion is at the end.

## What the web audit measured (evidence)

- `GET /v3/api-docs` lists all 175 operations; names and JSON types of every response field match
  what the backend really sends (609 fields checked against a running backend).
- **But:** 96 response fields come back as `null` while the spec does not mark them nullable;
  creates return 201 but the spec says 200; error responses (4xx/5xx) are not described at all; and
  headers the backend requires at runtime are documented as optional.
- Full list of gaps with evidence: `docs/web/architecture/api-inventory.md` (read-only for you),
  section "Gaps and surprises", and `docs/web/open-questions.md` → "Backend gaps" (Q-B01 … Q-B09).

---

## Item 1 — Make the OpenAPI spec tell the truth (fold into slice 18f)

**Where:** `core/src/main/java/com/oakebase/platform/internal/config/OpenApiConfig.java`,
`core/src/main/resources/application.yaml` (`springdoc:` block, line ~164), `core/pom.xml`
(`springdoc-openapi.version` 2.8.6 — 18f already asks whether a Spring Boot 4 line exists).

**Required outcome (each is a check in a contract test):**

1. **Nullability.** A response field that can be `null` is marked nullable; a field that is never
   null is marked required. Examples measured at runtime:
   - nullable: `ProductView.brand`, `.barcode`, `.categoryId`, `.taxCodeId`, `.parentProductId`,
     `.shelfLifeDays`, `.netWeight`, `.reorderPoint`; `CustomerView.creditLimit`, `.phone`,
     `.legalName`, `.bin`; `SupplierView.bin`, `.tin`, `.bankName`…; `OrganizationView.legalName`,
     `.bin`; `AccountView.role`; `FiscalPeriodView.closedAt`, `.closedBy`; `SessionView.lastUsedAt`;
     `UserView.lockedUntil`; every `CursorPage*.nextCursor`; `SalesOrderPage.nextCursorOccurredAt`.
   - required, never null: every `id`, `organizationId`, `code`, `name`, `status`, `version`,
     `items`.
   Decide *how* in the plan — do not guess what springdoc supports. Options to evaluate: OpenAPI
   3.1 output (`type: [string, "null"]`), a schema customizer driven by JSpecify `@Nullable` on
   record components (JSpecify is already on the classpath — `org.jspecify.annotations` is used in
   `platform/internal/security/*Filter.java`), or explicit `@Schema(nullable = true)` /
   `requiredMode`. Jackson currently **includes** null fields in JSON (no `NON_NULL` inclusion), so
   "present but null" is the truth to describe.
2. **Real status codes.** Document what the controller really returns: `201` for creates that use
   `ResponseEntity.created(...)` (e.g. `POST /api/v1/categories`, verified), `204` for empty bodies
   (e.g. `POST /api/v1/auth/logout`, `DELETE …` child rows), and the document writes that return
   `IdempotentResult.status()` (its javadoc: a replay reports the status "verbatim from whichever run
   produced body" — document the status the first run returns).
3. **Error responses.** Every operation references one shared error schema generated from
   `platform/internal/web/ErrorResponse.java` for the statuses `GlobalExceptionHandler.statusFor`
   can produce (400, 401, 403, 404, 409, 412, 422, 428, 429, 500, 503). A global customizer is
   fine; per-controller annotations are not required.
4. **Required headers.** `If-Match` is required on the 18 master-data `PUT`s that call
   `ETag.require(...)`; `Idempotency-Key` is required on the 25 operations that call
   `IdempotencyKey.require(...)`. **Do not** change their `@RequestHeader(required = false)` — that
   would turn today's 428 `COMMON.PRECONDITION_REQUIRED` / `COMMON.IDEMPOTENCY_KEY_REQUIRED` into a
   generic 400. Mark them required **in the spec only** (an `OperationCustomizer` that detects the
   call, or `@Parameter(required = true)`).
5. Keep what 18f already plans: unique `operationId`s, module tags, `/v3/api-docs.yaml` permitted,
   the `OpenApiConfig` description corrected (master-data writes do **not** take `Idempotency-Key`).

**Tests:** an OpenAPI contract test (e.g. `OpenApiContractIT`) that loads `/v3/api-docs` and asserts
the examples above: `ProductView.brand` nullable, `ProductView.id` required, `POST /api/v1/categories`
has `201`, every operation has the error schema on 4xx, `PUT /api/v1/products/{id}` has a required
`If-Match`, `POST /api/v1/sales-orders` has a required `Idempotency-Key`.

**I verify by hand:** `curl -s localhost:8080/v3/api-docs | jq '.components.schemas.ProductView'`
shows `brand` nullable and `id` required; `jq '.paths["/api/v1/categories"].post.responses | keys'`
shows `201` and error codes.

---

## Item 2 — `/me` must say which organization the user belongs to (Q-B01)

**Why:** `GET /api/v1/organizations` returns only organizations where the caller holds
`ORGANIZATION.READ` **at organization scope** (`OrganizationService.findAll`). A user whose grants are
all at one warehouse (a storekeeper, a cashier) gets an **empty list**, and `/me` does not name their
organization — the web app cannot build a single organization-scoped request for them.

**Where:** `core/src/main/java/com/oakebase/identity/internal/web/MeController.java`
(`record MeView`). The account's organization is `identity.account.organization_id`
(`identity/internal/domain/Account.java`). `CurrentUser` (`platform/api/security/CurrentUser.java`)
has no organization today — decide in the plan whether to extend that platform contract or to read
the account inside `identity` (MeController is in `identity`, so it may use `identity` internals).

**Required outcome:** `MeView` gains `organization: { id, code, name }` (the account's own
organization; for a super admin, still their account's organization). Code/name come from the
published `OrganizationQuery.findById` — no new permission check (it is the user's own organization).

**Tests:** `MeController` IT: a user with only a warehouse-scoped grant gets their organization in
`/me`; super admin gets theirs.

**I verify by hand:** sign in as a warehouse-only user → `curl /api/v1/me` → `organization.code`
present.

---

## Item 3 — Names for referenced ids, without N+1 (Q-B07)

**Why:** documents return only ids — `SalesOrderResponse.customerId`, lines `productId`/`uomId`,
`DeliveryResponse.warehouseId`, `SalesInvoiceResponse.customerId`, `PurchaseOrderResponse.supplierId`,
`StockMovementView.productId`, `DueDeliveryResponse.customerId`, `AssignmentView.roleId`/`scopeId` —
and there is no batch lookup. A list of 50 orders would need 50 customer lookups from the browser.

**Where:** the `*Response` records in `sales/internal/web/view/` and `purchasing/internal/web/response/`,
`inventory/api/view/StockMovementView.java`, `identity/internal/web/view/AssignmentView.java`, the list endpoints added in 18d/18e, and the published queries
`catalog/api/query/ProductQuery.java`, `customer/api/query/CustomerQuery.java`,
`supplier/api/query/SupplierQuery.java` (none has a batch method today).

**Required outcome (recommended shape — confirm in the plan):**
- Document headers carry `customerCode` + `customerName` / `supplierCode` + `supplierName`
  (and `warehouseCode`, `branchCode` where shown); lines carry `productCode`, `productName`,
  `uomCode`.
- Resolved with **one query per referenced type per response or page** — add batch methods such as
  `Map<UUID, ProductSummary> summariesOf(Collection<UUID> ids)` to the published queries. The module
  direction rule holds (`sales → customer, catalog`; `purchasing → supplier, catalog`).
- These are **current** display names, not a legal snapshot; say so in the javadoc.

**Tests:** a query-count test proving a 50-row page resolves names in a constant number of queries;
raw-SQL-seeded tests for each new published query method (`CLAUDE.md`: every `api/query` method).

---

## Item 4 — Search on product, customer and supplier lists (Q-B04)

**Why:** pickers ("choose a product") and finding a record by code or name. Today the lists have no
text filter (customers only `stage`).

**Where:** `ProductController`/`ProductService`/`ProductRepository`, `CustomerController`/…,
`SupplierController`/… (the cursor queries added in 18a/18c).

**Required outcome:** optional `?q=` on `GET /api/v1/products`, `/customers`, `/suppliers`: matches
code prefix (case-insensitive) or name contains (case-insensitive); same `{items, nextCursor}`
envelope and `(code, id)` order; empty `q` = no filter. Include an index plan for the name match
(e.g. `pg_trgm` GIN or `lower(name) text_pattern_ops` — decide and justify with `EXPLAIN`).

**Tests:** seeded list tests for prefix, contains, case, and paging through a filtered list.

---

## Item 5 — Stock on hand for a warehouse (Q-B05)

**Why:** `GET /api/v1/inventory/balances` requires both `warehouseId` **and** `productId`
(`inventory/internal/web/InventoryController.java` ~line 60), so "what is in this warehouse" is
impossible.

**Required outcome:** `productId` optional; without it, return a cursor page
(`{items, nextCursor}`) of the warehouse's balances with product code/name (item 3), ordered stably
(e.g. product code, product id, batch). Same `INVENTORY.READ` at warehouse scope.

---

## Item 6 — Idempotency on master-data creates (Q-B03)

**Why:** `CLAUDE.md` rule 13 says every state-changing endpoint accepts `Idempotency-Key`; today only
the 25 document writes do. A retried "create product" returns `PRODUCT.CODE_TAKEN` (409) instead of
replaying the first response.

**Required outcome:** master-data **creates** (products, categories, customers, suppliers,
branches, warehouses, users, roles, accounts, fiscal years, batches, recurring templates, UoMs, tax
codes, addresses, contacts, interactions, conversions) accept an **optional** `Idempotency-Key` and
replay the stored response for the same key, via the existing `IdempotencyGuard`. Optional, so
nothing that works today breaks. Update `CLAUDE.md` rule 13's tag honestly.

---

## Item 7 — Owner decisions, do NOT implement without my answer

- **Money/quantities as JSON strings** instead of numbers (Q-B06)? Numbers are exact in JavaScript
  only to ~15–16 digits. Present the trade-off in the plan; I decide.
- **Refresh grace window** (Q-B09, `docs/core/BACKLOG.md` → identity): only needed if the web app
  runs more than one instance. Not now.
- **Sales READ is checked at organization scope** before any order command
  (`SalesOrderService.requireReadVisible`), so a warehouse cashier must hold `SALES.READ` for the
  whole organization to confirm an order in their own warehouse. Confirm this is intended (check
  purchasing for the same pattern); change nothing without my answer.

## Item 8 — Already planned, the web app is waiting on it

- **18d:** sales orders, purchase orders, stock movements, reservations and the audit log move to
  `{items, nextCursor}`.
- **18e:** list endpoints for deliveries, sales invoices, customer receipts, goods receipts, supplier
  invoices, supplier payments, direct purchases, journal entries — include item 3's names in them
  from the start.

## Suggested order (confirm with me)

1. Item 1 (with 18f) and item 2 — they unblock the web foundations.
2. 18d, then 18e with item 3's names built in.
3. Item 3 for the existing document detail responses.
4. Items 4, 5, 6.

---
