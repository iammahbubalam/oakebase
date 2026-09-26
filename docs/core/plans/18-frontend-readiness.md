# Plan 18 — backend readiness for the frontend

Status: **approved 2026-09-26** (owner). Section C changed by the owner's answer: the chart is
created **automatically**, not by an endpoint — see C.

## Slices

Too big for one sitting, so it lands in six reviewable slices, in this order:

| Slice | Content | State |
|---|---|---|
| 18a | `Cursor`/`CursorPage`, `COMMON.INVALID_CURSOR`; products, categories, UoMs, tax codes paged | **done 2026-09-26** |
| 18b | C — chart + current fiscal year created with the organization; start-up backfill | **done 2026-09-26** |
| 18c | A — remaining master lists (customers, interactions, suppliers, batches, accounts, roles, recurring templates, users) | **done 2026-09-26** |
| 18d | A — existing cursor endpoints move to the envelope (sales/purchase orders, movements, reservations, audit log) | next |
| 18e | B — the eight new document lists, indexes, isolation tests | |
| 18f | D + E — `make demo`, OpenAPI polish | |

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
checked in the service at organization/branch scope (rule 12); an out-of-scope `organizationId` is a
404, not 403 (rule 16). Each gets the index its query actually uses.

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

- Every operation gets a stable `operationId` and a module `tag` (a generated client's function
  names come from these — they must not change when a Java method is renamed).
- `/v3/api-docs.yaml` permitted like `/v3/api-docs` (the audit found it 401s).
- `OpenApiConfig`'s description corrected (it claims every write takes `Idempotency-Key`; master data
  uses `If-Match` instead).
- Check whether a springdoc release built for Spring Boot 4 exists (2.8.6 is the Boot 3 line) and
  move to it if so; if not, record why 2.8.6 stays.
- A test that asserts every operation has an `operationId` and a tag, so this can't drift.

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
- `platform/internal/config/OpenApiConfig.java`; `SecurityConfig` (yaml path).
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
- OpenAPI test: every operation has `operationId` + tag.
- Touches Test 6 (isolation) for eight new endpoints; no other of the nine changes.

## How the human verifies it by hand

```bash
make demo                                   # prints logins
curl ".../api/v1/deliveries?organizationId=$ORG&limit=2"      # items + nextCursor
curl ".../api/v1/deliveries?organizationId=$ORG&limit=2&cursor=<nextCursor>"   # next 2
curl -X POST .../api/v1/organizations -d '{...}'   # then GET .../accounts?organizationId=<new> → full chart
open http://localhost:8080/swagger-ui.html  # every operation grouped by module, named
```

## Open questions

- None. Owner answered: chart and current fiscal year created automatically with the company.
