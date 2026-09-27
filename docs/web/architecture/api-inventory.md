# API inventory — what the backend offers the web app

**Generated 2026-09-27** from the backend's own OpenAPI spec (`GET /v3/api-docs`, backend at commit
`9a4cbd4`, which includes core plans 18a–18c) joined with a scan of every `*Controller.java` and the
service method it calls. Permissions were read from the `authorization.require/has(...)` calls in
the services; the ones that live in another service (addresses, contacts, conversions,
reservations, templates' draft preparation) were checked by hand. **If this file and the code
disagree, the code wins** — regenerate it (see the end) and fix this file.

The committed spec is `web/src/lib/api/openapi.json`; the types generated from it are
`web/src/lib/api/schema.d.ts` (`pnpm gen:api`, drift check `pnpm gen:api:check`).

## Summary

| | |
|---|---|
| Operations | **175** in 45 controllers, 9 modules + platform |
| Lists | 31 cursor `{items,nextCursor}` · **5 old cursor shape** (moving in core plan 18d) · rest unpaged but bounded by a parent |
| Reads by id | 31 |
| Creates / commands / updates / deletes | 35 / 46 / 19 / 8 |
| `Idempotency-Key` **required** (428 without it) | 25 — every **document** write (orders, receipts, invoices, payments, journal, stock) |
| `If-Match` **required** (428 without it, 412 when stale) | 18 — every master-data `PUT` |

## Conventions the whole API follows (verified in code)

| Topic | What the backend does | Where |
|---|---|---|
| Base path | `/api/v1/…`; state changes are commands `POST /{id}/confirm`, never `PATCH status` | spec §13.1 |
| Auth | `Authorization: Bearer <access JWT>` (RS256, 15 min). Refresh tokens rotate; **reusing an old one revokes the whole session family** (`IDENTITY.INVALID_SESSION`). `X-Device-Id` required on login/refresh | `AuthController`, `application.yaml` `access-ttl: PT15M`, `refresh-ttl: P30D` |
| Error body | `{code, message, correlationId, timestamp, details[{field?, issue}]}` — branch on `code` only | `docs/core/api/error-catalog.md` (208 codes) |
| Statuses used | 400 validation · 401 unauthenticated · 403 forbidden · 404 not found **or out of scope** · 405 · 406 · 409 conflict · **412** version conflict · 415 · **422** unprocessable (e.g. closed period) · **428** missing `If-Match`/`Idempotency-Key` · 429 rate limited (`Retry-After`) · 500 · **503** `COMMON.CONCURRENT_CONTENTION` (lock wait) | `GlobalExceptionHandler.statusFor` |
| Out of scope | 404 with the same code as a missing id; **lists out of scope return an empty page**, not 403 | `Problem.NOT_FOUND`, `*Service.listFor` |
| Idempotency | Document writes require `Idempotency-Key`; replay returns the stored response; same key + different body → 409 `COMMON.IDEMPOTENCY_KEY_CONFLICT` ("or still being processed — wait and retry with the same key") | `IdempotencyKey.require`, `IdempotencyGuardImpl` |
| Optimistic locking | Master-data reads return `ETag: "<version>"`; `PUT` requires `If-Match`; stale → 412 `COMMON.VERSION_CONFLICT` | `ETag.require`, `withETag` |
| Pagination (new) | `?cursor=&limit=` (default 50, max 200); response `{items, nextCursor}`; opaque, tagged cursor; foreign/garbled → 400 `COMMON.INVALID_CURSOR`; no total count | `platform/api/web/Cursor.java` |
| Correlation | Accepts and returns `X-Correlation-Id`; also in every error body | `CorrelationIdFilter` |
| Money / quantity | `NUMERIC(19,4)` / `NUMERIC(19,6)` serialized as **JSON numbers** (not strings) | OpenAPI `type: number` |
| Business time | `occurredAt` (ISO instant) on every document; organization carries `timezone` and `fiscalYearStartMonth` | `OrganizationView` |

## Gaps and surprises the frontend must know

Each is also an entry in `docs/web/open-questions.md` where a decision or a backend change is needed.

| # | Finding | Evidence | Effect on the web app |
|---|---|---|---|
| G-1 | **No list endpoint** for deliveries, sales invoices, customer receipts, goods receipts, supplier invoices, supplier payments, direct purchases, journal entries — only `GET /{id}` | this file; core plan 18 slice **18e** (not built) | Their list screens are **BLOCKED** until 18e. Detail and create screens are not. |
| G-2 | Sales orders, purchase orders, stock movements, reservations and the audit log still use the **old cursor** (`entries`, `nextCursorOccurredAt`+`nextCursorId`, or `nextCursor` uuid) | `SalesOrderPage`, `PurchaseOrderPage`, `MovementPage`, `ReservationPage`, `Page` | Wait for core plan **18d** rather than build against a shape that is about to change. |
| G-3 | Master-data creates/commands (products, customers, suppliers, branches, warehouses, users, roles, accounts, fiscal years, templates, batches…) **do not accept `Idempotency-Key`** | `idempotency` column below; `CLAUDE.md` rule 13 is tagged `[plan 03]` | A retried create can hit `…CODE_TAKEN` (409) instead of replaying. UI treats "already exists" after a retry as a probable duplicate, not a failure. Backend decision needed → Q-B03. |
| G-4 | `/me` does **not say which organization the user belongs to**; `GET /organizations` only lists organizations where the user holds `ORGANIZATION.READ` at organization scope | `MeController.MeView`, `OrganizationService.findAll` | A branch- or warehouse-only user (a storekeeper) gets **no organization at all**, so the app cannot build any organization-scoped request. Backend change needed → Q-B01. |
| G-5 | Response views have **no `required` and no `nullable` markers**; request bodies mark only `@NotNull` fields as required (`@NotBlank` fields such as `name` are not). **Checked against the running backend (2026-09-27, 609 response fields over 27 endpoints): names and types all match, but 96 fields come back as `null` while the generated type says `string`/`number`** (e.g. `ProductView.brand`, `CustomerView.creditLimit`, `CursorPage*.nextCursor`) | `ProductView` etc. have no `required` array; `CreateCategoryRequest.required = [code, organizationId]`; runtime check script in the Phase 1 notes | Types say `name?: string` for fields that are never null. Weakens type safety across the app → Q-B02 (springdoc can mark record components required). |
| G-6 | `operationId`s are not unique (`get`, `update`, `list` repeat); tags are controller class names | spec | Harmless for `openapi-fetch` (it keys by path); core plan 18 slice **18f** fixes it. |
| G-7 | `If-Match` and `Idempotency-Key` are declared `required: false` in the spec but are required at runtime (428) | spec vs `ETag.require`/`IdempotencyKey.require` | Types will not force us to send them — the web's mutation helper must (see `data-flow.md`). |
| G-8 | Products list has **no search and no status filter** (only `organizationId` + cursor); customers filter by `stage` only; no list offers sort options | spec query params | A product picker over hundreds of products cannot search. Needs `?q=` (code/name) at least on products, customers, suppliers → Q-B04. |
| G-9 | `GET /inventory/balances` requires `warehouseId` **and** `productId` — there is no "stock on hand in this warehouse" list | spec | A stock overview screen is impossible today → Q-B05. |
| G-10 | Money travels as JSON numbers | spec `type: number` | Exact up to ~15–16 significant digits in JS. Safe for display at realistic SME amounts; the web never does money arithmetic (rule H7). Q-B06 asks whether to switch to strings before there are more clients. |
| G-11 | Some child rows are **hard-deleted** (`DELETE` customer/supplier address, contact, interaction; product UoM conversion; role assignment; my session) | this file | These are the only deletes in the UI, and only where the backend offers them (rule A7 applies to master data, not to these children). |
| G-12 | Document detail responses carry `version` but **no `ETag`**, and commands on documents take no `If-Match` | `SalesOrderController.get` etc. | Document state races surface as business 409s (`…NOT_DRAFT`, `…ALREADY_CANCELLED`); the UI reloads the document and shows the message. |
| G-13 | Documents carry **only ids** of what they reference — `SalesOrderResponse.customerId`, lines' `productId`/`uomId`, `DeliveryResponse.warehouseId`, `DueDeliveryResponse.customerId`, `StockMovementView.productId`, `AssignmentView.roleId`/`scopeId` — never a code or name, and there is **no batch lookup** (`GET /products?ids=…`) | `components.schemas.*Response` | A sales-order list of 50 rows needs up to 50 customer lookups; an order with 10 lines needs 10 product lookups. Doing that in the browser is an N+1 over HTTP (rule D11). Backend change needed → Q-B07. |
| G-14 | The spec documents **only `200`** for every operation: creates really return **201** (e.g. `POST /categories`), deletes/logout return 204, and **no error response (4xx/5xx) is described** | runtime check: `POST /api/v1/categories` → 201; `GET /products/{random}` → 404, spec lists only 200 | The generated client cannot type error bodies; `ApiError` (`data/api/errors.ts`) is the hand-written contract for them, matching `error-catalog.md`. Status checks use `response.ok`, never `=== 200`. |

## Endpoints by module

Column meanings: **Kind** — list/read/create/update/command/delete; **Permission** — what the
backend checks, and at which scope (`@ org` organization, `@ branch`, `@ warehouse`, `(global)` held
anywhere); "(filters)" means a list quietly returns only what you may see. `*` after a query
parameter means required.

### identity — sign-in, users, roles, sessions (21)

| Method | Path | What | Kind | Permission (checked by backend) | Idempotency-Key | If-Match / ETag |
|---|---|---|---|---|---|---|
| GET | `/api/v1/users/{accountId}/roles?organizationId*` | List | list · unpaged | IDENTITY.USER_READ @ org | — | — |
| POST | `/api/v1/users/{accountId}/roles` | Assign a role at a scope | create | IDENTITY.ROLE_ASSIGN @ org | — | — |
| DELETE | `/api/v1/users/{accountId}/roles/{assignmentId}` | Revoke | delete | IDENTITY.ROLE_ASSIGN @ org | — | — |
| POST | `/api/v1/auth/login` | Sign in | command | public (rate-limited) | — | — |
| POST | `/api/v1/auth/refresh` | Refresh tokens (rotates) | command | public (refresh token) | — | — |
| POST | `/api/v1/auth/logout` | Sign out (revoke refresh token) | command | public (refresh token) | — | — |
| GET | `/api/v1/me` | Who am I: grants, permissions | read | signed in | — | — |
| GET | `/api/v1/roles?organizationId*&cursor&limit` | List | list · cursor `{items,nextCursor}` | IDENTITY.ROLE_READ @ org | — | — |
| GET | `/api/v1/roles/{id}?organizationId*` | Get one | read | IDENTITY.ROLE_READ @ org | — | returns ETag |
| POST | `/api/v1/roles?organizationId*` | Create | create | IDENTITY.ROLE_MANAGE @ org | — | returns ETag |
| PUT | `/api/v1/roles/{id}?organizationId*` | Update | update | IDENTITY.ROLE_MANAGE @ org | — | **If-Match required** · returns ETag |
| POST | `/api/v1/roles/{id}/archive?organizationId*` | Archive | command | IDENTITY.ROLE_MANAGE @ org | — | — |
| GET | `/api/v1/me/sessions` | My live sessions | list · unpaged | signed in (own sessions) | — | — |
| DELETE | `/api/v1/me/sessions/{id}` | End one of my sessions | delete | signed in (own sessions) | — | — |
| POST | `/api/v1/users/{accountId}/revoke-sessions?organizationId*` | End all of a user's sessions | command | IDENTITY.SESSION_REVOKE @ org | — | — |
| GET | `/api/v1/users?organizationId*&cursor&limit` | List | list · cursor `{items,nextCursor}` | IDENTITY.USER_READ @ org | — | — |
| GET | `/api/v1/users/{id}?organizationId*` | Get one | read | IDENTITY.USER_READ @ org | — | — |
| POST | `/api/v1/users?organizationId*` | Create | create | IDENTITY.USER_MANAGE @ org | — | — |
| POST | `/api/v1/users/{id}/password?organizationId*` | Reset a user's password | command | IDENTITY.USER_MANAGE @ org | — | — |
| POST | `/api/v1/users/{id}/disable?organizationId*` | Disable account | command | IDENTITY.USER_MANAGE @ org | — | — |
| POST | `/api/v1/users/{id}/enable?organizationId*` | Enable account | command | IDENTITY.USER_MANAGE @ org | — | — |

### organization — organizations, branches, warehouses (18)

| Method | Path | What | Kind | Permission (checked by backend) | Idempotency-Key | If-Match / ETag |
|---|---|---|---|---|---|---|
| GET | `/api/v1/organizations/{organizationId}/branches` | List for an organization | list · unpaged | ORGANIZATION.BRANCH_READ (filters) @ branch | — | — |
| GET | `/api/v1/branches/{id}` | Get one | read | ORGANIZATION.BRANCH_READ @ branch | — | returns ETag |
| POST | `/api/v1/branches` | Create | create | ORGANIZATION.BRANCH_MANAGE @ org | — | returns ETag |
| PUT | `/api/v1/branches/{id}` | Update | update | ORGANIZATION.BRANCH_MANAGE @ branch | — | **If-Match required** · returns ETag |
| POST | `/api/v1/branches/{id}/archive` | Archive | command | ORGANIZATION.BRANCH_MANAGE @ branch | — | returns ETag |
| POST | `/api/v1/branches/{id}/activate` | Activate | command | ORGANIZATION.BRANCH_MANAGE @ branch | — | returns ETag |
| GET | `/api/v1/organizations` | List | list · unpaged | ORGANIZATION.READ (filters) @ org | — | — |
| GET | `/api/v1/organizations/{id}` | Get one | read | ORGANIZATION.READ @ org | — | returns ETag |
| POST | `/api/v1/organizations` | Create | create | super admin only | — | returns ETag |
| PUT | `/api/v1/organizations/{id}` | Update | update | ORGANIZATION.MANAGE @ org | — | **If-Match required** · returns ETag |
| POST | `/api/v1/organizations/{id}/archive` | Archive | command | ORGANIZATION.MANAGE @ org | — | returns ETag |
| POST | `/api/v1/organizations/{id}/activate` | Activate | command | ORGANIZATION.MANAGE @ org | — | returns ETag |
| GET | `/api/v1/organizations/{organizationId}/warehouses` | List for an organization | list · unpaged | ORGANIZATION.WAREHOUSE_READ (filters) @ warehouse | — | — |
| GET | `/api/v1/warehouses/{id}` | Get one | read | ORGANIZATION.WAREHOUSE_READ @ warehouse | — | returns ETag |
| POST | `/api/v1/warehouses` | Create | create | ORGANIZATION.WAREHOUSE_MANAGE @ org | — | returns ETag |
| PUT | `/api/v1/warehouses/{id}` | Update | update | ORGANIZATION.WAREHOUSE_MANAGE @ warehouse | — | **If-Match required** · returns ETag |
| POST | `/api/v1/warehouses/{id}/archive` | Archive | command | ORGANIZATION.WAREHOUSE_MANAGE @ warehouse | — | returns ETag |
| POST | `/api/v1/warehouses/{id}/activate` | Activate | command | ORGANIZATION.WAREHOUSE_MANAGE @ warehouse | — | returns ETag |

### catalog — products, categories, units, tax codes, prices (26)

| Method | Path | What | Kind | Permission (checked by backend) | Idempotency-Key | If-Match / ETag |
|---|---|---|---|---|---|---|
| GET | `/api/v1/categories?organizationId*&cursor&limit` | List | list · cursor `{items,nextCursor}` | CATALOG.CATEGORY_READ (filters) @ org | — | — |
| GET | `/api/v1/categories/{id}` | Get one | read | CATALOG.CATEGORY_READ @ org | — | returns ETag |
| POST | `/api/v1/categories` | Create | create | CATALOG.CATEGORY_MANAGE @ org | — | returns ETag |
| PUT | `/api/v1/categories/{id}` | Update | update | CATALOG.CATEGORY_MANAGE @ org | — | **If-Match required** · returns ETag |
| POST | `/api/v1/categories/{id}/archive` | Archive | command | CATALOG.CATEGORY_MANAGE @ org | — | returns ETag |
| POST | `/api/v1/categories/{id}/activate` | Activate | command | CATALOG.CATEGORY_MANAGE @ org | — | returns ETag |
| GET | `/api/v1/products/{productId}/price?organizationId*` | Get one | read | CATALOG.PRICE_READ @ org | — | returns ETag |
| PUT | `/api/v1/products/{productId}/price` | Set current price | update | CATALOG.PRICE_MANAGE @ org | — | **If-Match required** · returns ETag |
| GET | `/api/v1/products?organizationId*&cursor&limit` | List | list · cursor `{items,nextCursor}` | CATALOG.PRODUCT_READ (filters) @ org | — | — |
| GET | `/api/v1/products/{id}` | Get one | read | CATALOG.PRODUCT_READ @ org | — | returns ETag |
| GET | `/api/v1/products/{id}/variants` | Variants of a product | list · unpaged | CATALOG.PRODUCT_READ (filters) @ org | — | — |
| POST | `/api/v1/products` | Create | create | CATALOG.PRODUCT_MANAGE @ org | — | returns ETag |
| PUT | `/api/v1/products/{id}` | Update | update | CATALOG.PRODUCT_MANAGE @ org | — | **If-Match required** · returns ETag |
| POST | `/api/v1/products/{id}/archive` | Archive | command | CATALOG.PRODUCT_MANAGE @ org | — | returns ETag |
| POST | `/api/v1/products/{id}/activate` | Activate | command | CATALOG.PRODUCT_MANAGE @ org | — | returns ETag |
| GET | `/api/v1/tax-codes?cursor&limit` | List | list · cursor `{items,nextCursor}` | CATALOG.TAX_CODE_READ (global) | — | — |
| GET | `/api/v1/tax-codes/{id}` | Get one | read | CATALOG.TAX_CODE_READ (global) | — | returns ETag |
| POST | `/api/v1/tax-codes` | Create | create | CATALOG.TAX_CODE_MANAGE (global) | — | returns ETag |
| PUT | `/api/v1/tax-codes/{id}` | Update | update | CATALOG.TAX_CODE_MANAGE (global) | — | **If-Match required** · returns ETag |
| GET | `/api/v1/uoms?cursor&limit` | List | list · cursor `{items,nextCursor}` | CATALOG.UOM_READ (global) | — | — |
| GET | `/api/v1/uoms/{id}` | Get one | read | CATALOG.UOM_READ (global) | — | returns ETag |
| POST | `/api/v1/uoms` | Create | create | CATALOG.UOM_MANAGE (global) | — | returns ETag |
| PUT | `/api/v1/uoms/{id}` | Update | update | CATALOG.UOM_MANAGE (global) | — | **If-Match required** · returns ETag |
| GET | `/api/v1/products/{productId}/conversions` | List | list · unpaged | CATALOG.PRODUCT_READ @ org | — | — |
| POST | `/api/v1/products/{productId}/conversions` | Create | create | CATALOG.PRODUCT_MANAGE @ org | — | — |
| DELETE | `/api/v1/products/{productId}/conversions/{conversionId}` | Delete (child row) | delete | CATALOG.PRODUCT_MANAGE @ org | — | — |

### customer — customers, addresses, contacts, interactions (23)

| Method | Path | What | Kind | Permission (checked by backend) | Idempotency-Key | If-Match / ETag |
|---|---|---|---|---|---|---|
| GET | `/api/v1/customers/{customerId}/addresses` | List | list · unpaged | CUSTOMER.READ @ org | — | — |
| POST | `/api/v1/customers/{customerId}/addresses` | Create | create | CUSTOMER.MANAGE @ org | — | returns ETag |
| PUT | `/api/v1/customers/{customerId}/addresses/{addressId}` | Update | update | CUSTOMER.MANAGE @ org | — | **If-Match required** · returns ETag |
| DELETE | `/api/v1/customers/{customerId}/addresses/{addressId}` | Delete (child row) | delete | CUSTOMER.MANAGE @ org | — | — |
| GET | `/api/v1/customers/{customerId}/contacts` | List | list · unpaged | CUSTOMER.READ @ org | — | — |
| POST | `/api/v1/customers/{customerId}/contacts` | Create | create | CUSTOMER.MANAGE @ org | — | returns ETag |
| PUT | `/api/v1/customers/{customerId}/contacts/{contactId}` | Update | update | CUSTOMER.MANAGE @ org | — | **If-Match required** · returns ETag |
| DELETE | `/api/v1/customers/{customerId}/contacts/{contactId}` | Delete (child row) | delete | CUSTOMER.MANAGE @ org | — | — |
| GET | `/api/v1/customers?organizationId*&stage&cursor&limit` | List | list · cursor `{items,nextCursor}` | CUSTOMER.READ (filters) @ org | — | — |
| GET | `/api/v1/customers/lookup?organizationId*&phone*` | Find by phone (counter lookup) | read | CUSTOMER.READ @ org | — | returns ETag |
| GET | `/api/v1/customers/{id}` | Get one | read | CUSTOMER.READ @ org | — | returns ETag |
| POST | `/api/v1/customers` | Create | create | CUSTOMER.MANAGE @ org | — | returns ETag |
| PUT | `/api/v1/customers/{id}` | Update | update | CUSTOMER.MANAGE @ org | — | **If-Match required** · returns ETag |
| POST | `/api/v1/customers/{id}/archive` | Archive | command | CUSTOMER.MANAGE @ org | — | returns ETag |
| POST | `/api/v1/customers/{id}/activate` | Activate | command | CUSTOMER.MANAGE @ org | — | returns ETag |
| POST | `/api/v1/customers/{id}/qualify` | Stage: LEAD → PROSPECT | command | CUSTOMER.MANAGE @ org | — | returns ETag |
| POST | `/api/v1/customers/{id}/convert` | Stage: PROSPECT → CUSTOMER | command | CUSTOMER.MANAGE @ org | — | returns ETag |
| POST | `/api/v1/customers/{id}/deactivate` | Stage: → INACTIVE | command | CUSTOMER.MANAGE @ org | — | returns ETag |
| POST | `/api/v1/customers/{id}/reactivate` | Stage: INACTIVE → CUSTOMER | command | CUSTOMER.MANAGE @ org | — | returns ETag |
| GET | `/api/v1/customers/{customerId}/interactions?cursor&limit` | List | list · cursor `{items,nextCursor}` | CUSTOMER.READ @ org | — | — |
| POST | `/api/v1/customers/{customerId}/interactions` | Create | create | CUSTOMER.MANAGE @ org | — | returns ETag |
| PUT | `/api/v1/customers/{customerId}/interactions/{interactionId}` | Update | update | CUSTOMER.MANAGE @ org | — | **If-Match required** · returns ETag |
| DELETE | `/api/v1/customers/{customerId}/interactions/{interactionId}` | Delete (child row) | delete | CUSTOMER.MANAGE @ org | — | — |

### supplier — suppliers, addresses, contacts (14)

| Method | Path | What | Kind | Permission (checked by backend) | Idempotency-Key | If-Match / ETag |
|---|---|---|---|---|---|---|
| GET | `/api/v1/suppliers/{supplierId}/addresses` | List | list · unpaged | SUPPLIER.READ @ org | — | — |
| POST | `/api/v1/suppliers/{supplierId}/addresses` | Create | create | SUPPLIER.MANAGE @ org | — | returns ETag |
| PUT | `/api/v1/suppliers/{supplierId}/addresses/{addressId}` | Update | update | SUPPLIER.MANAGE @ org | — | **If-Match required** · returns ETag |
| DELETE | `/api/v1/suppliers/{supplierId}/addresses/{addressId}` | Delete (child row) | delete | SUPPLIER.MANAGE @ org | — | — |
| GET | `/api/v1/suppliers/{supplierId}/contacts` | List | list · unpaged | SUPPLIER.READ @ org | — | — |
| POST | `/api/v1/suppliers/{supplierId}/contacts` | Create | create | SUPPLIER.MANAGE @ org | — | returns ETag |
| PUT | `/api/v1/suppliers/{supplierId}/contacts/{contactId}` | Update | update | SUPPLIER.MANAGE @ org | — | **If-Match required** · returns ETag |
| DELETE | `/api/v1/suppliers/{supplierId}/contacts/{contactId}` | Delete (child row) | delete | SUPPLIER.MANAGE @ org | — | — |
| GET | `/api/v1/suppliers?organizationId*&cursor&limit` | List | list · cursor `{items,nextCursor}` | SUPPLIER.READ (filters) @ org | — | — |
| GET | `/api/v1/suppliers/{id}` | Get one | read | SUPPLIER.READ @ org | — | returns ETag |
| POST | `/api/v1/suppliers` | Create | create | SUPPLIER.MANAGE @ org | — | returns ETag |
| PUT | `/api/v1/suppliers/{id}` | Update | update | SUPPLIER.MANAGE @ org | — | **If-Match required** · returns ETag |
| POST | `/api/v1/suppliers/{id}/archive` | Archive | command | SUPPLIER.MANAGE @ org | — | returns ETag |
| POST | `/api/v1/suppliers/{id}/activate` | Activate | command | SUPPLIER.MANAGE @ org | — | returns ETag |

### inventory — stock, batches, adjustments, transfers, reservations (10)

| Method | Path | What | Kind | Permission (checked by backend) | Idempotency-Key | If-Match / ETag |
|---|---|---|---|---|---|---|
| GET | `/api/v1/inventory/batches?productId*&includeInactive&cursor&limit` | List | list · cursor `{items,nextCursor}` | INVENTORY.READ (filters) @ org | — | — |
| GET | `/api/v1/inventory/batches/{id}` | Get one | read | INVENTORY.READ @ org | — | — |
| POST | `/api/v1/inventory/batches` | Create | create | INVENTORY.ADJUST @ org | — | — |
| POST | `/api/v1/inventory/batches/{id}/block` | Block a batch | command | INVENTORY.ADJUST @ org | — | — |
| POST | `/api/v1/inventory/batches/{id}/activate` | Activate | command | INVENTORY.ADJUST @ org | — | — |
| POST | `/api/v1/inventory/adjustments` | Stock adjustment (in/out, reason) | create | INVENTORY.ADJUST @ warehouse | **required** | — |
| POST | `/api/v1/inventory/transfers` | Transfer between warehouses | create | INVENTORY.TRANSFER @ warehouse | **required** | — |
| GET | `/api/v1/inventory/balances?warehouseId*&productId*&batchId` | Stock balances (warehouse + product) | list · unpaged | INVENTORY.READ (filters) @ warehouse | — | — |
| GET | `/api/v1/inventory/movements?warehouseId*&productId&reasonCode&from&to&cursorOccurredAt&cursorId&limit` | Stock movement ledger | list · **old cursor shape** (18d) | INVENTORY.READ (filters) @ warehouse | — | — |
| GET | `/api/v1/inventory/reservations?warehouseId*&productId&status&cursorCreatedAt&cursorId&limit` | List | list · **old cursor shape** (18d) | INVENTORY.READ @ warehouse | — | — |

### purchasing — PO → receipt → invoice → payment, direct purchase (16)

| Method | Path | What | Kind | Permission (checked by backend) | Idempotency-Key | If-Match / ETag |
|---|---|---|---|---|---|---|
| POST | `/api/v1/direct-purchases` | Record | create | PURCHASING.DIRECT_PURCHASE @ warehouse | **required** | — |
| GET | `/api/v1/direct-purchases/{id}` | Get one | read | PURCHASING.READ @ org | — | — |
| POST | `/api/v1/goods-receipts` | Receive goods against a PO | create | PURCHASING.RECEIVE @ warehouse | **required** | — |
| POST | `/api/v1/goods-receipts/{id}/reverse` | Reverse (creates a reversing document) | command | PURCHASING.RECEIVE @ warehouse | **required** | — |
| GET | `/api/v1/goods-receipts/{id}` | Get one | read | PURCHASING.READ @ org | — | — |
| POST | `/api/v1/purchase-orders` | Create | create | PURCHASING.MANAGE @ org | **required** | — |
| POST | `/api/v1/purchase-orders/{id}/approve` | Approve (commit to buy) | command | PURCHASING.APPROVE @ org | **required** | — |
| POST | `/api/v1/purchase-orders/{id}/cancel` | Cancel | command | PURCHASING.MANAGE @ org | **required** | — |
| POST | `/api/v1/purchase-orders/{id}/close` | Close (stop further fulfilment) | command | PURCHASING.MANAGE @ org | **required** | — |
| GET | `/api/v1/purchase-orders/{id}` | Get one | read | PURCHASING.READ @ org | — | — |
| GET | `/api/v1/purchase-orders?organizationId*&status&cursorOccurredAt&cursorId&limit` | List | list · **old cursor shape** (18d) | PURCHASING.READ (filters) @ org | — | — |
| POST | `/api/v1/supplier-invoices` | Record | create | PURCHASING.INVOICE @ org | **required** | — |
| GET | `/api/v1/supplier-invoices/{id}` | Get one | read | PURCHASING.READ @ org | — | — |
| POST | `/api/v1/supplier-payments` | Record | create | PURCHASING.PAY @ org | **required** | — |
| GET | `/api/v1/supplier-payments/{id}` | Get one | read | PURCHASING.READ @ org | — | — |
| GET | `/api/v1/suppliers/{supplierId}/statement?organizationId*&from&to` | Statement (chronological, running balance) | list · unpaged | PURCHASING.READ @ org | — | — |

### sales — order → delivery → invoice → receipt, quick sale, templates, prices (28)

| Method | Path | What | Kind | Permission (checked by backend) | Idempotency-Key | If-Match / ETag |
|---|---|---|---|---|---|---|
| POST | `/api/v1/customer-prices` | Set current price | create | SALES.MANAGE_PRICES @ org | **required** | — |
| GET | `/api/v1/customer-prices?organizationId*&customerId*` | Price history for a customer | list · unpaged | SALES.READ (filters) @ org | — | — |
| GET | `/api/v1/sales-prices/suggest?organizationId*&customerId*&productId*&uomId*` | Suggested price for customer + product + unit | read | SALES.READ @ org | — | — |
| POST | `/api/v1/customer-receipts` | Record | create | SALES.RECEIVE @ org | **required** | — |
| GET | `/api/v1/customer-receipts/{id}` | Get one | read | SALES.READ @ org | — | — |
| GET | `/api/v1/customers/{customerId}/statement?organizationId*&from&to` | Statement (chronological, running balance) | list · unpaged | SALES.READ @ org | — | — |
| POST | `/api/v1/deliveries` | Record a delivery | create | SALES.SELL @ warehouse | **required** | — |
| POST | `/api/v1/deliveries/{id}/reverse` | Reverse (creates a reversing document) | command | SALES.SELL @ warehouse | **required** | — |
| GET | `/api/v1/deliveries/{id}` | Get one | read | SALES.READ @ org | — | — |
| POST | `/api/v1/sales-orders/quick-sale` | Quick sale: order → deliver → invoice (→ receipt) in one call | command | SALES.SELL (+ SALES.RECEIVE when amountPaidNow) @ warehouse | **required** | — |
| POST | `/api/v1/recurring-order-templates` | Create | create | SALES.MANAGE_TEMPLATES @ org | — | returns ETag |
| PUT | `/api/v1/recurring-order-templates/{id}` | Update | update | SALES.MANAGE_TEMPLATES @ org | — | **If-Match required** · returns ETag |
| POST | `/api/v1/recurring-order-templates/{id}/pause` | Pause | command | SALES.MANAGE_TEMPLATES @ org | — | returns ETag |
| POST | `/api/v1/recurring-order-templates/{id}/resume` | Resume | command | SALES.MANAGE_TEMPLATES @ org | — | returns ETag |
| POST | `/api/v1/recurring-order-templates/{id}/archive` | Archive | command | SALES.MANAGE_TEMPLATES @ org | — | returns ETag |
| GET | `/api/v1/recurring-order-templates/due?organizationId*&date*` | Customers due a delivery on a date | list · unpaged | SALES.READ (filters) @ org | — | — |
| POST | `/api/v1/recurring-order-templates/due/drafts` | Prepare draft orders for due templates | command | SALES.SELL (via SalesOrderService, per template warehouse) @ warehouse | **required** | — |
| GET | `/api/v1/recurring-order-templates/{id}` | Get one | read | SALES.READ @ org | — | returns ETag |
| GET | `/api/v1/recurring-order-templates?organizationId*&customerId*&cursor&limit` | List | list · cursor `{items,nextCursor}` | SALES.READ (filters) @ org | — | — |
| POST | `/api/v1/sales-invoices` | Record | create | SALES.SELL @ warehouse | **required** | — |
| GET | `/api/v1/sales-invoices/{id}` | Get one | read | SALES.READ @ org | — | — |
| POST | `/api/v1/sales-orders` | Create | create | SALES.SELL @ warehouse | **required** | — |
| POST | `/api/v1/sales-orders/{id}/confirm` | Confirm (credit check + stock reservation) | command | SALES.SELL @ warehouse | **required** | — |
| PUT | `/api/v1/sales-orders/{id}/lines/{lineId}/price` | Price a DRAFT line | update | SALES.SELL @ warehouse | **required** | — |
| POST | `/api/v1/sales-orders/{id}/cancel` | Cancel | command | SALES.MANAGE @ org | **required** | — |
| POST | `/api/v1/sales-orders/{id}/close` | Close (stop further fulfilment) | command | SALES.MANAGE @ org | **required** | — |
| GET | `/api/v1/sales-orders/{id}` | Get one | read | SALES.READ @ org | — | — |
| GET | `/api/v1/sales-orders?organizationId*&status&cursorOccurredAt&cursorId&limit` | List | list · **old cursor shape** (18d) | SALES.READ (filters) @ org | — | — |

### accounting — chart, fiscal calendar, journal, ledger reads (17)

| Method | Path | What | Kind | Permission (checked by backend) | Idempotency-Key | If-Match / ETag |
|---|---|---|---|---|---|---|
| GET | `/api/v1/accounts?organizationId*&status&cursor&limit` | List | list · cursor `{items,nextCursor}` | ACCOUNTING.READ (filters) @ org | — | — |
| GET | `/api/v1/accounts/{id}` | Get one | read | ACCOUNTING.READ @ org | — | returns ETag |
| POST | `/api/v1/accounts` | Create | create | ACCOUNTING.MANAGE_ACCOUNTS @ org | — | returns ETag |
| PUT | `/api/v1/accounts/{id}` | Update | update | ACCOUNTING.MANAGE_ACCOUNTS @ org | — | **If-Match required** · returns ETag |
| POST | `/api/v1/accounts/{id}/archive` | Archive | command | ACCOUNTING.MANAGE_ACCOUNTS @ org | — | returns ETag |
| POST | `/api/v1/accounts/{id}/activate` | Activate | command | ACCOUNTING.MANAGE_ACCOUNTS @ org | — | returns ETag |
| GET | `/api/v1/fiscal-years?organizationId*` | List fiscal years | list · unpaged | ACCOUNTING.READ (filters) @ org | — | — |
| GET | `/api/v1/fiscal-years/{id}` | Get one fiscal year (with periods) | read | ACCOUNTING.READ @ org | — | returns ETag |
| POST | `/api/v1/fiscal-years` | Create a fiscal year (12 periods) | create | ACCOUNTING.MANAGE_ACCOUNTS @ org | — | returns ETag |
| POST | `/api/v1/fiscal-periods/{id}/close` | Close a fiscal period | command | ACCOUNTING.CLOSE_PERIOD @ org | — | returns ETag |
| POST | `/api/v1/fiscal-periods/{id}/reopen` | Reopen a closed period | command | ACCOUNTING.CLOSE_PERIOD @ org | — | returns ETag |
| POST | `/api/v1/journal-entries` | Post a manual journal entry | create | ACCOUNTING.POST @ org | **required** | — |
| GET | `/api/v1/journal-entries/{id}` | Get one | read | ACCOUNTING.READ @ org | — | — |
| POST | `/api/v1/journal-entries/{id}/reverse` | Reverse (creates a reversing document) | command | ACCOUNTING.POST @ org | **required** | — |
| GET | `/api/v1/ledger/trial-balance?organizationId*&fiscalYearId*&asOf` | Trial balance | list · unpaged | ACCOUNTING.READ @ org | — | — |
| GET | `/api/v1/ledger/accounts/{accountId}/balance?asOf` | One account's balance | read | ACCOUNTING.READ @ org | — | — |
| GET | `/api/v1/ledger/entries?organizationId*&sourceDocType*&sourceDocId*` | Journal entries for a source document | list · unpaged | ACCOUNTING.READ @ org | — | — |

### platform — audit log, signing keys (2)

| Method | Path | What | Kind | Permission (checked by backend) | Idempotency-Key | If-Match / ETag |
|---|---|---|---|---|---|---|
| GET | `/api/v1/audit-log?cursor&limit&actorId&entityType&entityId` | List | list · **old cursor shape** (18d) | super admin only | — | — |
| GET | `/.well-known/jwks.json` | Public signing keys | read | public | — | — |

## Regenerating this file

1. Start the backend on the throwaway database: `POSTGRES_DB=oakebase_web make run`.
2. `cd web && pnpm gen:api` (writes `src/lib/api/openapi.json` + `schema.d.ts`), then stop the backend.
3. Re-run the controller scan (a small Python script kept with the Phase 1 working notes; task
   W-084 turns it into `pnpm api:inventory`) and replace the tables above. Hand-verified entries are
   the ones listed as "checked by hand" at the top — re-check them.
