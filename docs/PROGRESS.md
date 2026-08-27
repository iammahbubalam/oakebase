# Oakebase — Progress Checkpoint

**Read this first every session.** Update it when a slice lands.

| | |
|---|---|
| Current phase | **Phase 1** — `organization` done. `identity` next: plan at `docs/plans/02-identity.md`, slice A delivered. |
| Next action | Plan 02 **slice B** — `platform/api/security` contracts. Slice A (warehouse under organization) is done. |
| Last updated | 2026-08-27 |
| Blocked on | nothing |
| Build | `./mvnw verify` — 102 tests green (66 unit, 36 integration), zero warnings |

Spec: `docs/architecture/02-architecture-specification.md` · Rules: `CLAUDE.md`

---

## Phase 0 — Foundation

Nothing business-facing. The point is that every rule in `CLAUDE.md` becomes mechanically enforced *before* there is code to violate it.

- [x] **Dependencies** — ArchUnit 1.4.1 (test scope), Testcontainers 1.21.3, `micrometer-tracing-bridge-otel`, `spring-boot-starter-flyway`. **No modularity framework.** Security deferred to Phase 1, where it lands with `identity`.
- [x] **Package skeleton** — 10 module packages, each with `package-info.java` stating its purpose and that `internal` is module-private
- [x] **`shared` value types** — `Money` (scale 4, currency-guarded), `Quantity` (scale 6, signed), `Uuid7` (RFC 9562 time-ordered ids)
- [x] **`ModuleBoundaryTest`** — 8 ArchUnit rules: internals are module-private, the §5.2 dependency matrix, no cycles, `shared` depends on nothing, `@Transactional` only in `internal.service`, domain free of web/persistence, web never reaches persistence, no floating-point fields. **Verified by deliberate violation** — a `catalog` class touching `organization.internal` with a `double` field tripped 3 rules; removed, green again.
- [x] **Flyway baseline** `V1__baseline.sql` — 9 module schemas, `platform.forbid_mutation()` guard, `idempotency_key`, `outbox`, `audit_log`, `document_sequence`
- [x] **Testcontainers base class** — `AbstractIntegrationTest`, real Postgres 18, JVM-wide singleton container
- [x] **Error model** — `Problem` / `ErrorCode` / `DomainException` / `CommonError` in `platform.api`; one `@RestControllerAdvice`; `CorrelationIdFilter`. No HTTP knowledge below the web layer.
- [ ] **Idempotency** — table, interceptor, replay behaviour
- [ ] **Outbox** — table done; still needs `@TransactionalEventListener(AFTER_COMMIT)` dispatch, `@Scheduled` poller using `SELECT ... FOR UPDATE SKIP LOCKED`, retry with backoff (spec §11.2)
- [ ] **Security** — JWT filter, refresh token store. Secret from env; **refuse to start if absent**.
- [ ] **Observability** — structured JSON logging, correlation ID in MDC, OTel wiring, Micrometer
- [x] **CI** — `.github/workflows/build.yml`: `mvn verify` on every push, plus a check that the generated error catalog was committed

**Exit criterion:** the boundary test fails on a deliberate violation, and `mvn verify` is green without it.

---

## Phase 1 — Organization + Identity

`organization` first — `identity` depends on it for scope assignments.

- [x] `organization` — organization, branch, warehouse. Full vertical slice, 18 endpoints, ETag/`If-Match`, seeded bootstrap row. Plan: `docs/plans/01-organization.md`.
- [x] **Warehouse under organization** (plan 02 slice A) — `branch_id` removed; branch and warehouse are siblings.
- [ ] `identity` — user, role, permission, `user_role_scope`
- [ ] `AuthorizationService` + `ScopeQuery` in `identity/api`
- [ ] **Test 6** — branch A user cannot reach branch B by direct id (404, not 403)

**Exit criterion:** Test 6 passes.

---

## Phase 2 — Catalog + Partner

- [ ] `catalog` — product, category, UoM + conversions, tax code, price list
- [ ] `partner` — party with CUSTOMER/SUPPLIER roles, addresses, contacts, terms
- [ ] `batch` master (product, batch no, manufactured/expiry dates)

**Exit criterion:** master data CRUD with scope enforcement working.

---

## Phase 3 — Inventory + Accounting  ← the phase that matters

Do not rush this one. Everything downstream assumes both ledgers are correct.

- [ ] `stock_movement` append-only ledger, signed quantities, always references a source document
- [ ] `stock_balance` derived row with `@Version`
- [ ] `stock_reservation` + expiry sweep job
- [ ] Adjustments (reason mandatory), inter-warehouse transfers as a movement pair
- [ ] Moving weighted average valuation
- [ ] Batch/expiry on the ledger grain; expired-batch blocking
- [ ] `account`, `fiscal_year`, `fiscal_period`
- [ ] `journal_entry` + `journal_line`, balanced by aggregate invariant **and** deferred DB constraint
- [ ] `REVOKE UPDATE, DELETE` on all ledger tables
- [ ] AR/AP as journal lines tagged with `partner_id`; index `(account_id, partner_id)`
- [ ] `payment_allocation`
- [ ] **Tests 2, 3, 4, 7**

**Exit criterion:** tests 2, 3, 4 and 7 pass.

---

## Phase 4 — Purchasing

- [ ] PO (draft → approved), partial receipt, over-receipt rejected beyond tolerance
- [ ] GRN → stock movements + `Dr Inventory / Cr GRNI`
- [ ] Supplier invoice → `Dr GRNI, Dr VAT Input / Cr AP[partner]`
- [ ] Payment → `Dr AP[partner] / Cr Bank` + allocation
- [ ] Document numbering under `SELECT FOR UPDATE`

**Exit criterion:** full purchase cycle, trial balance zero.

---

## Phase 5 — Sales

- [ ] SO confirm → availability check + credit exposure + reservation, all synchronous
- [ ] Delivery → consume reservation, issue movements, `Dr COGS / Cr Inventory`
- [ ] Invoice → `Dr AR[partner] / Cr Revenue, Cr VAT Output`
- [ ] Receipt → `Dr Bank / Cr AR[partner]` + allocation
- [ ] **Test 9** end-to-end

**Exit criterion:** Test 9 passes. This is V1.

---

## Decision log

Deviations from the spec, and choices the spec left open. Append; do not rewrite history.

| Date | Decision | Reason |
|---|---|---|
| 2026-08-26 | Spec accepted as written | — |
| 2026-08-26 | **No Spring Modulith or any modularity framework.** Own module model: package structure + ArchUnit rules. Own `outbox` table + scheduled poller instead of an event publication registry. | Keeps the module model, package layout and Boot version independent of a third party's release schedule. Costs ~1 day. |
| 2026-08-26 | **Append-only enforced by trigger, not `REVOKE`** (spec §7.5 said grants). `platform.forbid_mutation()` fires `BEFORE UPDATE OR DELETE`. | A revoked grant does not constrain the table owner, and this deployment connects as the owner. The trigger applies to every role. Grants can be layered on later if a separate application role is introduced. |
| 2026-08-26 | **Security deferred from Phase 0 to Phase 1**, landing with `identity`. | A JWT filter with no user store to authenticate against is scaffolding. `organization` endpoints go in unsecured and are locked down the moment `identity` exists — within the same phase, before anything else is built on them. |
| 2026-08-26 | Docker API version pinned to 1.44 via the `api.version` system property in the Surefire config. | Testcontainers defaults to Docker API 1.32; Engine 25+ rejects anything below 1.40 (`client version 1.32 is too old`). Neither `DOCKER_API_VERSION` nor `TESTCONTAINERS_API_VERSION` is honoured — only the system property. |
| 2026-08-26 | **UUIDv7 over `bigint`** for primary keys. | `bigint` is simpler and readable, and a single DB sequence already satisfies "unique across the whole business" — so uniqueness was never the argument. Two things decided it. First, with `bigint` a row has no identity until the database assigns one, so an aggregate cannot raise a domain event referencing itself before being flushed; with UUIDv7 the aggregate is complete in memory and saved once. That matters in every module from Phase 3 on. Second, offline sell-then-sync is explicitly a possible future, and changing a key type across live ledgers is a rewrite, not a migration. UUIDv7 keeps index locality, so the classic "UUIDs fragment the index" objection — which was about v4 — does not apply. |
| 2026-08-26 | **No hand-rolled UUID generator.** Deleted `shared/Uuid7.java`. Entities use Hibernate `@UuidGenerator(style = Style.VERSION_7)`; raw SQL uses Postgres 18 `DEFAULT uuidv7()`. | Java has no UUIDv7 — `java.util.UUID` offers only v4, v3 and parsing, even in 25. But two stable implementations were already on the classpath, so owning fifty lines of clock-skew and monotonicity handling bought nothing. No new dependency. |
| 2026-08-26 | **`occurred_at` (business time) separate from `created_at` (system time)** on every document and ledger movement. Spec ERD updated; `stock_movement.occurred_on date` became `occurred_at timestamptz`. | Goods received Thursday and keyed Sunday; a June expense posted 3 July at close; a Friday stock count entered Monday. One timestamp forces a choice between a wrong report and a falsified audit trail, and makes month-close impossible. Costs one column now, costs a backfill-from-guesswork after Phase 3 ships. Not an offline concern — it was first raised as one, which was wrong. |
| 2026-08-27 | **Dev environment.** compose = Postgres 18 + pgAdmin only (Redis removed); profiles split `application.yaml` / `-dev` / `-prod`; `Makefile` as the entry point; `.env.example` committed, `.env` ignored. | Redis was in compose but not in `pom.xml` and not in the architecture — a container nobody uses is one somebody eventually wires up by accident. Base config carries **no datasource**, so booting without a profile fails loudly instead of connecting somewhere unintended. |
| 2026-08-27 | **Postgres 18 volume is `/var/lib/postgresql`, not `/var/lib/postgresql/data`.** | PG18 moved PGDATA to `/var/lib/postgresql/18/docker` and declares the volume one level up. The pre-18 path silently produces a container that loses everything on recreate. |
| 2026-08-27 | **No `char(n)` anywhere — `varchar` + `CHECK`.** | Postgres stores `char(n)` as `bpchar` and space-pads to width, so `'BD'` and `'BD '` compare oddly, and Hibernate refuses the type against a `String` field. **Spec §7.2 still says `currency_code CHAR(3)` — fix before accounting.** |
| 2026-08-27 | **Shared JPA base classes** `AuditableEntity` / `LifecycleEntity`, plus `Code`, `Text`, `LifecycleStatus` in `shared`. | Three aggregates would otherwise have duplicated id, audit columns, `@Version`, equals/hashCode, status lifecycle and text helpers. `Branch` fell from 230 to 106 lines. `@Version` is inherited, so rule 7 cannot be forgotten. `LifecycleStatus` moved out of `organization/api` so catalog and partner need not import another module to agree on two words. |
| 2026-08-27 | **A warehouse belongs to an organization, not a branch.** `branch_id` removed from `organization.warehouse`; branch and warehouse are siblings. `V2` edited in place and the database rebuilt, rather than stacking a corrective migration. | The shipped model asserted every warehouse is owned by exactly one branch. The business has a central distribution centre supplying several branches, branches with small stores of their own, and stock moving between them — that warehouse could not be represented at all. Deliberately **not** a nullable `branch_id`: `NULL` is ambiguous between "central by design" and "not filled in", which then needs a discriminator and a paired `CHECK`. None of that is needed once the relationship is simply absent. Consequence: scope no longer cascades branch → warehouse, so a branch manager does not implicitly gain the central warehouse — stricter, and it falls out of the model. Editing `V2` is valid only pre-production; once live, migrations are append-only. |
| 2026-08-27 | **Authorization inverted; dependency matrix corrected.** `identity` is now `mayNotBeAccessedByAnyLayer()`. The contract (`AuthorizationService`, `CurrentUser`, `Permission`, `ScopeRef`) will live in `platform/api/security`; `identity` implements it. | The matrix said `identity` was reachable only by `purchasing` and `sales`, which was wrong twice over: every module needs a permission check, and `identity` already depends on `organization` for scope assignments — so `organization → identity` would be a **cycle** the boundary test fails on. Inverting it keeps the graph acyclic and means a module calls `authorization.require(...)` without learning that `identity` exists. Corrected in `CLAUDE.md`, spec §5.2, and `ModuleBoundaryTest`. |
| 2026-08-27 | **Spec §7.2 `currency_code CHAR(3)` → `varchar(3)` + CHECK.** | Same `bpchar` padding trap that broke `address_country` during plan 01. Fixed in the spec before `accounting` copies it. |
| 2026-08-27 | **Error design fixed for scale.** One exception class (`DomainException`); a failure is an `ErrorCode` enum constant. Moved to `platform/api/error/`. Codes carry `description()`. Three new tests: global code uniqueness, `MODULE.CONDITION` naming, and generation of `docs/api/error-catalog.md`. Two new ArchUnit rules: `DomainException` is the only throwable, and HTTP types may not appear below the web layer. | At V1 this reaches ~135 codes across nine modules. Two things fail on their own at that size: two modules define the same code, or someone repurposes a published one — either breaks clients with nothing in any log. The exception-per-error alternative would be ~135 classes carrying only a name. The handler maps *families*, so it never grows: nine modules or thirty, same four methods. Verified the rule bites by adding a stray `RuntimeException` subclass and watching the build fail. |
| 2026-08-27 | **JPA base classes moved `shared` → `platform.api`.** | `LifecycleEntity` needed to throw `DomainException`, but `shared` may depend on nothing and the boundary test would have rejected it. The rule was right and the placement was wrong: base classes are cross-cutting mechanics, not value types. `shared` is now purely values (Money, Quantity, Address, Code, Text, LifecycleStatus). |
| 2026-08-27 | **Views are flushed before being returned** from every mutating service method. | Without it the view — and the `ETag` built from it — carries the pre-update `@Version`, so a client's next `If-Match` is stale on arrival and every second write 412s. Caught by an integration test asserting `version == 1`. |
| 2026-08-27 | **Boot 4 module/package moves that fail loudly:** `spring-boot-starter-jackson` (Jackson **3**, databind at `tools.jackson.databind`; annotations stay `com.fasterxml.jackson`), and `spring-boot-starter-webmvc-test` for `@AutoConfigureMockMvc`, now at `org.springframework.boot.webmvc.test.autoconfigure`. | Same pattern as Flyway: Boot 4 split autoconfiguration per technology. Expect it for every new integration — the failure is a missing class, not silent, except Flyway which was silent. |
| 2026-08-27 | `spring-boot-starter-flyway` replaces bare `flyway-core`. | Spring Boot 4 split autoconfiguration into per-technology modules. With only `flyway-core` on the classpath there is no `FlywayAutoConfiguration`, so **migrations silently never run** and the app starts happily against an empty schema. Worth remembering for every other integration. |

---

## Open questions

Tracked in spec §2.3. Blocking status here.

| # | Question | Blocks | Status |
|---|---|---|---|
| Q-1 | Bangladesh VAT — Mushak 6.3 fields, gapless numbering required? | Phase 4 invoicing | **Ask an accountant.** Design supports either answer. |
| Q-2 | POS / offline in scope? | Nothing in V1 | UUIDv7 keys keep the door open |
| Q-3 | Credit-limit enforcement point | Phase 5 | Default: at SO confirmation |
| Q-4 | Negative stock permitted? | Phase 3 | Default: denied, per-warehouse flag |
| Q-5 | Landed cost on purchases | Deferred | Movement carries `unit_cost`, addable later |

---

## Notes to self

- `docker-compose.yml` and `Dockerfile` are currently in `.gitignore` and therefore untracked. Probably wrong — compose is normally tracked, `.env` is the part that stays secret.
- If the schedule slips, slip **Sales**, not the ledger tests.
- Reconciliation drift (test 2) is the alert that matters most in production. Wire it to something that pages you.
