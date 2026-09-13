# Plan 01 — `organization` module

Status: **DONE** · revision 2 · implemented 2026-08-27 · Phase 1

> **Superseded in one respect:** this plan put `warehouse` under `branch`. It is not — branch and
> warehouse are siblings under an organization (plan 02 §1). The schema below is kept as the record
> of what was planned; `V2__organization.sql` is the truth.
>
> Delivered. 85 tests green. Deviations from this plan are in the `docs/core/PROGRESS.md`
> decision log: JPA base classes moved to `platform.api`, and services flush before
> returning a view so the ETag reflects the post-write version.

> Revision 2 folds in a self-review: immutable codes, `Address` as a shared value object,
> organization timezone, `If-Match` optimistic locking, unarchive, `Idempotency-Key` removed
> from this slice, auditing explicitly deferred, and a seeded bootstrap.

---

## Goal

The structural spine every other module scopes to: **Organization → Branch → Warehouse**.

After this slice you can create a company, give it branches, give each branch warehouses, and every downstream module has real ids to point at. It is also the **walking skeleton** — the first time migration → entity → service → controller → test runs end to end, which is what proves the module shape before four more modules copy it.

Chosen first because `identity` depends on it: scope assignments (user X holds role R at branch B) need branches to exist. Domain logic here is near zero, which is exactly what you want in the slice that is really testing the plumbing.

---

## Scope

**In**

- Three tables, three aggregates, create / read / update / archive / activate
- `Address` as a reusable value object in `shared/`
- Published `api/` contracts the other modules will call
- `allow_negative_stock` per warehouse — answers open question Q-4
- `fiscal_year_start_month` and `timezone` on organization — both feed accounting's calendar in Phase 3
- A seeded first organization, so `identity` has something to scope against

**Out**

- **Authentication and authorization.** Endpoints are open in this slice. Locked down in plan 02 (`identity`), same phase, before anything is built on top. **Do not expose this build to a network.**
- **Audit-log writes.** `platform.audit_log` needs `actor_id`, and there are no users until plan 02. Auditing for this module is added there, in the same phase. Deliberate, not forgotten.
- **`Idempotency-Key`.** The platform interceptor does not exist yet, and accepting a header that does nothing is worse than not accepting it — it tells a client retries are safe when they are not. Added when the interceptor lands.
- Geo coordinates, opening hours, warehouse bin locations, branch-level config overrides, any UI

---

## Schema — `V2__organization.sql`

### `organization.organization`

| Column | Type | Notes |
|---|---|---|
| `id` | `uuid PK DEFAULT uuidv7()` | |
| `code` | `varchar(20) NOT NULL UNIQUE` | **immutable after creation** |
| `name` | `varchar(200) NOT NULL` | trading name |
| `legal_name` | `varchar(200)` | as registered |
| `bin` | `varchar(20)` | Business Identification Number (NBR VAT registration) |
| `base_currency` | `char(3) NOT NULL DEFAULT 'BDT'` | |
| `fiscal_year_start_month` | `smallint NOT NULL DEFAULT 7` | `CHECK BETWEEN 1 AND 12`. 7 = July. |
| `timezone` | `varchar(50) NOT NULL DEFAULT 'Asia/Dhaka'` | see below |
| `status` | `varchar(20) NOT NULL DEFAULT 'ACTIVE'` | `CHECK IN ('ACTIVE','ARCHIVED')` |
| `created_at/by`, `updated_at/by`, `version` | | audit columns + optimistic locking |

**Why `timezone` matters.** Everything is stored in UTC, correctly. But *"what was our stock on Friday?"* needs to know when Friday ended, and Bangladesh is UTC+6. Without a business timezone, every daily close, every day-boundary report and every fiscal period edge silently uses UTC and is six hours wrong. One column now; after Phase 3 it means re-deriving every period boundary. Same class of mistake as `occurred_at`.

### `organization.branch`

| Column | Type | Notes |
|---|---|---|
| `id` | `uuid PK DEFAULT uuidv7()` | |
| `organization_id` | `uuid NOT NULL` | **FK → organization** (same module, so a real FK) |
| `code` | `varchar(20) NOT NULL` | **immutable** |
| `name` | `varchar(200) NOT NULL` | |
| `address_*` | see `Address` below | embedded value object |
| `phone` | `varchar(50)` | |
| `email` | `varchar(200)` | |
| `status` | `varchar(20) NOT NULL DEFAULT 'ACTIVE'` | |
| audit + `version` | | |

`UNIQUE (organization_id, code)` · index `(organization_id, status)`

### `organization.warehouse`

| Column | Type | Notes |
|---|---|---|
| `id` | `uuid PK DEFAULT uuidv7()` | |
| `branch_id` | `uuid NOT NULL` | **FK → branch** |
| `code` | `varchar(20) NOT NULL` | **immutable** |
| `name` | `varchar(200) NOT NULL` | |
| `type` | `varchar(20) NOT NULL DEFAULT 'MAIN'` | `CHECK IN ('MAIN','RETAIL','TRANSIT','QUARANTINE')` |
| `allow_negative_stock` | `boolean NOT NULL DEFAULT false` | **Q-4**, per warehouse |
| `status` | `varchar(20) NOT NULL DEFAULT 'ACTIVE'` | |
| audit + `version` | | |

`UNIQUE (branch_id, code)` · index `(branch_id, status)`

**Why `type` now:** `TRANSIT` is what lets inter-warehouse transfers model real transit time later without touching the stock ledger — goods move into a transit warehouse, then out of it. `QUARANTINE` holds received-but-unchecked stock, which matters for perishables. One column now, no migration later.

### `shared.Address` — new value object

Six columns, embedded wherever an address is needed:

```
line1        varchar(200)
line2        varchar(200)
city         varchar(100)
district     varchar(100)
postal_code  varchar(20)
country      char(2) NOT NULL DEFAULT 'BD'    -- ISO 3166-1 alpha-2
```

Column names are prefixed per use — `address_line1`, `billing_address_line1` — so one entity can hold several.

**Why it exists:** `partner` needs addresses for customers *and* suppliers, billing *and* shipping. Without a value object that is the same six columns copied across four-plus tables, each with its own validation. Written once here, reused everywhere.

**Second benefit:** `Address` is a Java record used as a JPA `@Embeddable`. That is the exact mechanism `Money` and `Quantity` need, and it is currently **unproven** — audit finding C1. Building `Address` in this slice resolves that risk inside real work instead of a throwaway spike. If records turn out not to work as embeddables in Hibernate 7, we find out here, on a module with no money in it, and redesign all three value types before `catalog` needs a price.

---

## Aggregates — one deviation from the spec, flagged

Spec §4.4 lists `Organization` as an aggregate **containing** branches and warehouses.

**I propose three separate aggregate roots** referencing each other by id.

**Why:** one root means loading an organization loads every branch and warehouse, and editing one branch takes a version lock on the whole company. With 20 branches and 40 warehouses that is contention and load for nothing. Standard DDD guidance is small aggregates referencing by id — the invariant *"a warehouse belongs to a branch of this organization"* does not need transactional consistency, because branches do not move between organizations.

**Given up:** that rule moves from an aggregate invariant to a service check plus a database FK. Both enforced, neither bypassable.

| Root | Invariants |
|---|---|
| `Organization` | `fiscal_year_start_month` 1–12 · `timezone` a valid `ZoneId` · `base_currency` 3 chars · `code` immutable · cannot archive while it has active branches |
| `Branch` | belongs to an existing active organization · `code` immutable · cannot archive while it has active warehouses |
| `Warehouse` | belongs to an existing active branch · valid `type` · `code` immutable · cannot archive while stock exists *(deferred — no stock ledger until Phase 3; test written and `@Disabled` with a TODO)* |

---

## API surface

All under `/api/v1`. Lists are **offset-paged** — these collections are bounded (dozens, not millions), so cursor paging would be ceremony. `CLAUDE.md` mandates cursors only for unbounded collections such as ledgers.

```
POST   /organizations                      create
GET    /organizations                      list (offset paged)
GET    /organizations/{id}                 read           → ETag
PUT    /organizations/{id}                 update         ← If-Match required
POST   /organizations/{id}/archive
POST   /organizations/{id}/activate

GET    /organizations/{id}/branches        list branches of an organization
POST   /branches                           create
GET    /branches/{id}                      read           → ETag
PUT    /branches/{id}                      update         ← If-Match required
POST   /branches/{id}/archive
POST   /branches/{id}/activate

GET    /branches/{id}/warehouses           list warehouses of a branch
POST   /warehouses                         create
GET    /warehouses/{id}                    read           → ETag
PUT    /warehouses/{id}                    update         ← If-Match required
POST   /warehouses/{id}/archive
POST   /warehouses/{id}/activate
```

**Nested for lists, flat for direct access.** A branch cannot exist without an organization, so the nested form expresses the real containment; a direct id lookup does not need the parent in the path.

**Archive and activate are commands**, not `PUT status` — a state transition is an operation with rules, not a field assignment.

### Optimistic locking uses HTTP, not a body field

`GET` returns `ETag: "3"` from the entity's `version`. `PUT` requires `If-Match: "3"`. A stale value returns **`412 Precondition Failed`**. Missing header returns `428 Precondition Required`.

This is the standard HTTP mechanism for exactly this problem; a version field in the request body is a private convention that every client must be told about.

### Published contracts — `organization/api/`

```java
public interface OrganizationQuery {
    Optional<OrganizationView> findById(UUID id);
    boolean existsAndActive(UUID id);
    ZoneId timezoneOf(UUID id);              // accounting needs this for period boundaries
}

public interface BranchQuery {
    Optional<BranchView> findById(UUID id);
    boolean existsAndActive(UUID id);
    List<BranchView> findByOrganization(UUID organizationId);
}

public interface WarehouseQuery {
    Optional<WarehouseView> findById(UUID id);
    boolean existsAndActive(UUID id);
    UUID branchOf(UUID warehouseId);
    boolean allowsNegativeStock(UUID warehouseId);   // inventory calls this in Phase 3
}
```

`OrganizationView`, `BranchView`, `WarehouseView` are records. Entities never leave the module.

### Error codes

`ORGANIZATION.NOT_FOUND` · `ORGANIZATION.CODE_TAKEN` · `ORGANIZATION.CODE_IMMUTABLE` · `ORGANIZATION.HAS_ACTIVE_BRANCHES` · `ORGANIZATION.INVALID_TIMEZONE` · `BRANCH.NOT_FOUND` · `BRANCH.CODE_TAKEN` · `BRANCH.CODE_IMMUTABLE` · `BRANCH.HAS_ACTIVE_WAREHOUSES` · `BRANCH.ORGANIZATION_INACTIVE` · `WAREHOUSE.NOT_FOUND` · `WAREHOUSE.CODE_TAKEN` · `WAREHOUSE.CODE_IMMUTABLE` · `WAREHOUSE.BRANCH_INACTIVE`

Version conflicts are `412`, carrying `VERSION_CONFLICT`.

---

## Bootstrap — the chicken and egg

Once `identity` lands, creating an organization needs a permission → needs a user → needs a role assignment → needs a scope → which points at an organization that does not exist yet.

**Solution: a Flyway seed migration**, `V3__seed_organization.sql`, creating one organization with a fixed id and code from configuration.

Chosen over a first-run bootstrap endpoint (an endpoint that must then be secured or disabled, and can be re-triggered) and over a CLI command (another entry point to build and maintain). A migration runs once by construction, is versioned, and is visible in `flyway_schema_history`.

Plan 02 extends the same seed with an initial `SUPER_ADMIN` user scoped to it.

---

## Prerequisites — three fixes from the audit

Small, and this slice is the first thing that would suffer from them.

1. **Failsafe split** — `*IT.java` to Failsafe, `*Test.java` to Surefire, so unit tests run without Docker
2. **Empty-rule guard** in `ModuleBoundaryTest` — assert each module package actually contains classes, so `allowEmptyShould(true)` cannot hide a typo'd package name
3. **Correct `CLAUDE.md`** to state honestly which rules are test-enforced and which are review-only

*(The separate `Money` JPA spike is gone — `Address` proves the same mechanism inside real work.)*

---

## Files

```
core/src/main/resources/db/migration/
├── V2__organization.sql
└── V3__seed_organization.sql

core/src/main/java/.../shared/
└── Address.java                                    ← new, @Embeddable record

core/src/main/java/.../organization/
├── api/
│   ├── OrganizationQuery.java  BranchQuery.java  WarehouseQuery.java
│   └── OrganizationView.java   BranchView.java   WarehouseView.java   WarehouseType.java
└── internal/
    ├── domain/       Organization.java  Branch.java  Warehouse.java  Status.java
    ├── persistence/  OrganizationRepository.java  BranchRepository.java  WarehouseRepository.java
    ├── service/      OrganizationService.java  BranchService.java  WarehouseService.java
    └── web/          OrganizationController.java  BranchController.java  WarehouseController.java
                      + request / response records

core/src/test/java/.../organization/
├── OrganizationIT.java          vertical slice, Testcontainers
├── BranchIT.java
├── WarehouseIT.java
├── AddressEmbeddableIT.java     proves a record maps as @Embeddable  (audit C1)
└── OrganizationRulesTest.java   pure unit tests on aggregate invariants, no Spring
```

~27 files, roughly 1000 lines. `web` and `service` stay thin; the shape is what matters, because four more modules will copy it.

---

## Tests

| Test | Asserts |
|---|---|
| Boundary | `ModuleBoundaryTest` still green now that a module holds real classes |
| Create chain | org → branch → warehouse, persisted and readable |
| **Address embeddable** | a record round-trips through JPA into six columns — **resolves audit C1** |
| Unique codes | duplicate `code` within an organization → `409 BRANCH.CODE_TAKEN` |
| Cross-org codes | the same branch code under a *different* organization → allowed |
| **Immutable code** | `PUT` attempting to change `code` → `409 *.CODE_IMMUTABLE` |
| Archive guard | archiving an org with active branches → `409` |
| **Activate** | archive then activate restores `ACTIVE`; the row was never deleted |
| Inactive parent | creating a branch under an archived org → `409` |
| **If-Match** | correct ETag succeeds · stale → `412` · missing → `428` |
| Concurrent update | two `PUT`s with the same ETag → one wins, one `412` |
| Not found | unknown id → `404` with the right error code |
| **Timezone validation** | a bad `timezone` → `400 ORGANIZATION.INVALID_TIMEZONE` |
| Published API | `WarehouseQuery.allowsNegativeStock` and `OrganizationQuery.timezoneOf` return stored values |
| Seed | the bootstrap organization exists after migration |

Touches **none** of the nine mandatory tests — those begin at Phase 3. This slice proves the module shape.

---

## How you verify it

Start the app against local Postgres, then:

```bash
# 0. the seeded organization should already exist
curl -s localhost:8080/api/v1/organizations | jq

# 1. create a second organization
curl -s -X POST localhost:8080/api/v1/organizations \
  -H 'Content-Type: application/json' \
  -d '{"code":"KFL","name":"Your Company","legalName":"Your Company Ltd",
       "bin":"001234567-0101","fiscalYearStartMonth":7,"timezone":"Asia/Dhaka"}' | jq

# 2. a branch under it
curl -s -X POST localhost:8080/api/v1/branches \
  -H 'Content-Type: application/json' \
  -d '{"organizationId":"<ORG_ID>","code":"DHK","name":"Dhaka Branch",
       "address":{"line1":"12 Gulshan Ave","city":"Dhaka","district":"Dhaka",
                  "postalCode":"1212","country":"BD"},
       "phone":"+8801700000000"}' | jq

# 3. two warehouses, one allowing negative stock
curl -s -X POST localhost:8080/api/v1/warehouses -H 'Content-Type: application/json' \
  -d '{"branchId":"<BRANCH_ID>","code":"WH1","name":"Main Store","type":"MAIN"}' | jq
curl -s -X POST localhost:8080/api/v1/warehouses -H 'Content-Type: application/json' \
  -d '{"branchId":"<BRANCH_ID>","code":"RT1","name":"Shop Floor",
       "type":"RETAIL","allowNegativeStock":true}' | jq

# 4. nested listing
curl -s localhost:8080/api/v1/branches/<BRANCH_ID>/warehouses | jq

# 5. optimistic locking — note the ETag
curl -sD - localhost:8080/api/v1/branches/<BRANCH_ID> -o /dev/null | grep -i etag

curl -s -X PUT localhost:8080/api/v1/branches/<BRANCH_ID> \
  -H 'Content-Type: application/json' -H 'If-Match: "0"' \
  -d '{"name":"Dhaka Main Branch","address":{...},"phone":"+8801700000000"}' | jq

# repeat with the now-stale If-Match: "0"  → expect 412

# 6. the failures you should see
#    duplicate code       → 409 BRANCH.CODE_TAKEN
#    changing code on PUT → 409 BRANCH.CODE_IMMUTABLE
#    bad timezone         → 400 ORGANIZATION.INVALID_TIMEZONE
#    archive org w/ branch→ 409 ORGANIZATION.HAS_ACTIVE_BRANCHES
```

Then in psql:

```sql
SELECT o.code, o.timezone, b.code, b.address_city, w.code, w.type, w.allow_negative_stock
FROM organization.organization o
JOIN organization.branch b    ON b.organization_id = o.id
JOIN organization.warehouse w ON w.branch_id = b.id;

-- ids are v7 and sort in creation order; version increments on update
SELECT id, code, version, created_at, updated_at FROM organization.branch ORDER BY id;

-- archived rows are still there
SELECT code, status FROM organization.branch WHERE status = 'ARCHIVED';
```

**What to look for:** ids are UUIDv7 and ordered · `version` starts at 0 and increments · `Address` landed in six real columns, not a blob · archived rows still present, never deleted · every failure returned a structured error code, not a stack trace or a bare 500.

---

## Open questions

| # | Question | Default if unanswered |
|---|---|---|
| 1 | One organization, or several group companies in one deployment? | Support many, seed one |
| 2 | What `code` and `name` should the seeded organization have? | `code` from config, default `MAIN` |
| 3 | Can a branch use another branch's warehouse? | No — a warehouse belongs to exactly one branch |
| 4 | Is `bin` mandatory for VAT? | Optional now; confirm with your accountant (Q-1) |

---

## Estimate

Prerequisites ~1h · `Address` + migrations ~2h · aggregates + services ~4h · controllers, DTOs, ETag handling ~3h · tests ~4h.

**1.5 to 2 working days.** My earlier one-day figure was optimistic and did not include `Address`, ETags or the seed.

---

**Approve, change, or reject.** Nothing gets written until you say.
