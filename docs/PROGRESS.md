# Oakebase — Progress Checkpoint

**Read this first every session.** Update it when a slice lands.

| | |
|---|---|
| Current phase | **Phase 1 complete**, plus six items closed ahead of the phase order: plan 03 (audit-log read API, `Retry-After`), a critical fix (SUPER_ADMIN self-escalation), plan 04 (organization-bound roles), the branch/warehouse list-scope fix, a pre-launch migration consolidation (`V1`–`V5`, no gap), a database audit that found and fixed one N+1 the list-scope fix had introduced. |
| Next action | **Phase 2** — `catalog` + `partner`. No plan doc yet; write one and stop for approval, per the standing workflow. |
| Last updated | 2026-09-03 |
| Blocked on | nothing |
| Build | `./mvnw verify` — 461 tests green (212 unit, 249 integration) |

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
- [x] **B** — `platform/api/security`: the published authorization contract. `identity` implements it, so no module imports `identity`.
- [x] **C** — `organization` implements `ScopeHierarchy`. Org covers branch and warehouse; branch and warehouse cover only themselves.
- [x] **D** — `V4__identity.sql`, aggregates, permission sync. Startup populates `identity.permission` from each module's enum; a code no module declares is marked stale, never deleted.
- [x] **E1** — signing keys, `TokenIssuer` (RS256 + `kid`), JWKS endpoint, BCrypt, login. Refuses to start without `JWT_PRIVATE_KEY`.
- [x] **E2** — 30-day rotating refresh bound to a device, reuse detection revoking the family, logout, `/me/sessions`, admin revoke-sessions.
- [x] **F** — `AuthorizationServiceImpl` + `IdentityPrincipalResolver` + `JwtAuthenticationFilter`. Chain now denies by default; grants resolved per request, so revocation takes effect on the next call.
- [x] **G** — `RoleService`, `RoleAssignmentService`, `PrivilegeRules`. The four escalation rules of plan 02 §8, each with a test that goes red when the rule is deleted.
- [x] **H** — endpoints: `/auth/*`, `/me`, `/me/sessions`, users, roles, assignments.
- [x] **I** — `organization` services now check permission and scope. **Test 6 passes** — branch A user cannot reach branch B by direct id (404, not 403).
- [x] **J** — audit writes on every security path; `V5` seeds the `SUPER_ADMIN` role, and the first administrator comes from `BOOTSTRAP_ADMIN_PASSWORD` at startup, never from a migration.

394 tests green after the phase-1 audit (212 unit, 182 integration). **Phase 1 exit criterion met: Test 6 passes.**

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
| 2026-09-01 | **`RoleAssignment` does not extend `AuditableEntity`.** It declares its own id and keeps `granted_at` / `granted_by`. | The row is immutable — changing who holds what is a revoke and a grant. `updated_at`, `updated_by` and `@Version` describe an update path that must not exist, and `V4` never created the columns, so Hibernate schema validation failed the entire build. First append-only row in the system; a shared `ImmutableEntity` superclass waits until the second one (spec §7.5 lists four more). |
| 2026-09-01 | **`PermissionSyncService.syncOnStartup()` carries its own `@Transactional`.** | It calls `sync()` on itself, and Spring's proxy does not intercept self-invocation, so the startup sync ran with no transaction and the `@Modifying` `markStaleExcept` threw `TransactionRequiredException` inside `ApplicationReadyEvent` — which takes the whole context down, so all 58 integration tests errored at once rather than one failing. |
| 2026-09-01 | **Lockout counter resets when an expired lock is observed.** | It was a lifetime tally, not a consecutive one. After the first lockout every later failure was already at the threshold, so one wrong password every fifteen minutes re-locked the account forever: an attacker who never guesses the password could deny the owner access indefinitely. Found by review; `AccountTest.expiredLockResetsTheCount` fails without the fix. |
| 2026-09-01 | **Access tokens signed with RS256 (RSA-2048), not a shared `JWT_SECRET`.** Deviation from approved plan 02 §10, at the human's direction. | With HMAC, whatever can verify a token can mint one. The online store — or a proxy in front of this system — must verify without gaining the power to issue a token for any user. Switching later is not a config change: every live session breaks on deploy. Plan 02 §10 and ADRs 15–18. |
| 2026-09-01 | **The application never generates a signing key.** `make jwt-keygen` does, via openssl; `JWT_PRIVATE_KEY` absent means refuse to start, in every profile. | Auto-generating in dev requires a profile check to keep it out of production, and a wrong check means production silently signs with a self-generated key that changes each restart — every user logged out at every deploy, no error anywhere. No generation code, no check to get wrong. |
| 2026-09-01 | **`kid` in every token header from day one, and JWKS published at `/.well-known/jwks.json`.** | Adding `kid` later changes the token format. Without the JWKS endpoint nothing else can verify, and RS256 is then strictly worse than HMAC — slower, larger, no benefit. |
| 2026-09-01 | **`AuthenticationService.login()` is deliberately not `@Transactional`;** recording an attempt moved to `LoginAttempts`, a separate bean. | The failure path must commit the attempt counter while still rejecting the caller. Inside one transaction the `DomainException` rolled that write back, so the counter returned to zero after every attempt and **an account could never lock, however many passwords were tried**. Nothing reported it — the login was correctly rejected each time. A separate bean, not a method, because Spring's proxy does not intercept self-invocation. The documented exception to "one command, one transaction". |
| 2026-09-01 | **`SecurityConfig` ships with `anyRequest().permitAll()` until slice F.** | E1 issues tokens; nothing reads them until F's filter exists, so `authenticated()` would make every endpoint permanently unreachable rather than protected. `AuthenticationIT.notYetDenyingByDefault` asserts the open state and is written to fail once the filter lands, forcing the door to be closed rather than remembered. |
| 2026-09-01 | **RS256 pin in `RsaTokenIssuer.verify` is redundant today, kept deliberately.** | Removing it leaves every test green — Nimbus's `RSASSAVerifier` already rejects a non-RSA algorithm and `SignedJWT.parse` rejects an unsigned token. Verified by removing it. It stays so the protection does not rest solely on which verifier the method happens to construct. |
| 2026-09-01 | **Access tokens carry a `rlm` (realm) claim**, separate from `typ`. | The filter dispatches to a `PrincipalResolver` by realm so it never learns that `ecom` or `partner` exist. Reusing `typ` — which already means access-versus-refresh — would give one claim two unrelated meanings, and eventually let a customer's refresh token satisfy a check written for a staff access token. An unknown realm denies; it never falls back to a default. |
| 2026-09-01 | **`SecurityConfig` now denies by default**, and the open-door test in `AuthenticationIT` was inverted to assert 401. | Slice F supplied the filter that makes authentication possible, which is what E1 was waiting for. |
| 2026-09-01 | **Existing HTTP tests authenticate through one helper**, not at each call site. `OrganizationApiIT` routes all 25 requests through a private `perform(...)`; `VirtualThreadsIT` attaches a token to its real HTTP probe. | A request that skipped the helper would now 401 and fail loudly, so it cannot be forgotten quietly. They authenticate as `SUPER_ADMIN` deliberately: those classes test organization behaviour, not authorization, and the narrower-caller tests belong in slice I. |
| 2026-09-02 | **Family revocation runs in `SessionRevocations` with `REQUIRES_NEW`,** not inline in `RefreshTokenService.rotate()`. | Same trap as the lockout counter, and more dangerous. Reuse detection revoked the family and then threw to reject the request — which rolled the revocation back. The log said "revoked 1 tokens in family X", the request was correctly refused, and **the thief's copy of the session kept working**. Only a test reading the rows afterwards could tell. A separate bean, because Spring's proxy ignores self-invocation and `REQUIRES_NEW` on a local method would have joined the doomed transaction anyway. |
| 2026-09-02 | **`X-Device-Id` is required on login**, checked before the account is looked up. | A refresh token bound to nothing is not bound. Checking after the password would mean a correct password followed by a failure, which reads to the user as a wrong password. |
| 2026-09-02 | **`refresh_token.ip_first_seen` / `ip_last_seen` changed from `inet` to `varchar(45)`** in `V4` (edited in place, pre-production). | Display-only in the session list, never queried by subnet. `inet` would force a Hibernate type mapping or a native cast on every write for no gain. |
| 2026-09-02 | **Refresh tokens are hashed with SHA-256, not BCrypt.** | They are 256 bits of CSPRNG output — nothing to guess and no dictionary to try — so BCrypt's deliberate slowness would buy nothing and cost a quarter-second on every refresh. A fast hash is right for a high-entropy secret and wrong for a password; the reasoning is written into `TokenHashing` so the two are not confused later. |
| 2026-09-02 | **The four escalation rules live in one class, `PrivilegeRules`,** not spread across the two services that apply them. | They are one requirement. A rule enforced in two places drifts — the third caller added later applies one and not the other. |
| 2026-09-02 | **R2 is checked again at assignment, not only at role creation.** | Checking only at creation leaves a window: a powerful role built by the owner could be handed out by an administrator who could never have created it, granting exactly the permissions R2 exists to withhold. |
| 2026-09-02 | **R4 currently blocks non-super-admins from creating or assigning *any* role**, because `identity` is the only module declaring permissions, so every code is `IDENTITY.*`. | Correct behaviour, not a defect — it resolves itself as `catalog`, `inventory` and the rest declare theirs. It also made R2 untestable, so tests use `TestPermissions` (`TESTING.*`), a test-scope `PermissionCatalog` bean standing in for a second module. That bean is also proof of the claim that a module's permissions cost one enum and one bean. |
| 2026-09-02 | **`Role` now throws `DomainException`, not `IllegalStateException`.** | `IllegalStateException` has no `@ExceptionHandler`, so editing a system role answered **500** — an internal error for an ordinary refusal. New code: `IDENTITY.ROLE_IS_SYSTEM`. |
| 2026-09-02 | **Audit entries are written synchronously, in their own transaction** (`REQUIRES_NEW` via `TransactionTemplate`) — a departure from spec §11.1, which classifies audit as an async side effect. | An async event is only dispatched after commit, so every security event on a *rejecting* path — denied permission, refused login, detected token reuse — would be rolled back with the rejection and never recorded. The log would hold a complete record of every success and no trace of any attack. Verified: switching to `PROPAGATION_REQUIRED` fails `recordsPermissionDenied` and `recordsTokenReuse`. |
| 2026-09-02 | **`AuditLogWriter` uses `TransactionTemplate`, not `@Transactional`.** | Rule 5 puts that annotation only in `internal/service`, and this is a platform mechanism rather than an application service. My own boundary test caught it. The rule is worth more intact than with an exception carved out for one class. |
| 2026-09-02 | **`api/query` methods do not authorize; the calling module does.** Controllers call guarded methods (`listFor`, `getById`), published queries stay open. | `identity` calls `BranchQuery.existsAndActive` to validate a scope; requiring branch permissions there would mean the authorization system needed permission to do authorization. Where one method served both, it was split rather than overloaded. |
| 2026-09-02 | **Out-of-scope reads answer 404 with the *same error code* as a nonexistent id.** | Matching status alone is not enough — two responses differing only in `code` still reveal which ids are real. `BranchIsolationIT.outOfScopeLooksLikeAbsent` asserts both. |
| 2026-09-02 | **`OrganizationService.create` checks `superAdmin()` directly instead of a scoped permission.** | An organization that does not exist yet sits inside no scope, so there is nothing for a scoped check to check against. In a single-tenant deployment creating one is an owner-level act by definition. |
| 2026-09-02 | **No bootstrap account in `V5`.** The `SUPER_ADMIN` role is seeded; the first administrator is created at startup from `BOOTSTRAP_ADMIN_PASSWORD`, and if that is absent **no account is created** and a warning says so. | A password in a migration is a password in the repository — permanent, since a migration is never edited once it has run. A *generated* password would have to be printed to a log, which travels further than an environment variable. An unusable deployment that says why is the correct failure. |
| 2026-09-02 | **`SUPER_ADMIN` is seeded holding zero permission rows.** | The bypass is a branch in `AuthorizationService`. A role listing every permission would silently miss a new module's until someone extended it — a privilege *gap* nobody notices, because the owner just finds something does not work. |
| 2026-09-02 | **Audit of phase 1. Nine defects found and fixed**, listed below. | Recorded because each was invisible to a passing build, and the shape of each will recur. |
| 2026-09-02 | **N+1 on every authenticated request.** `IdentityPrincipalResolver` used `findAllById`, and `Role.permissionCodes` is an eager `@ElementCollection` — one extra select per role. Measured 4 queries for one role, 13 for ten. Now a fetch join, flat at 3. `RoleService.listActive` had the same bug. | `ResolverQueryCountIT` asserts the count does not grow with role count; the difference is invisible on a developer's two-role account. |
| 2026-09-02 | **Refresh rotation had a lost-update race.** Read → check `isSpent` → write, with no lock. Two concurrent refreshes both succeeded, leaving two live branches in one family and no theft signal. Now a conditional `claimForRotation` update. | Not a pessimistic lock: the device-mismatch path revokes the family from a `REQUIRES_NEW` transaction, which would have waited on a lock its own caller held, and deadlocked. |
| 2026-09-02 | **Lockout could be bypassed by guessing in parallel.** Concurrent failed logins collided on `Account.@Version`; the loser threw `ObjectOptimisticLockingFailureException` (a 412, not a 401) and **its attempt was never counted**. Now `findByIdForUpdate` serialises the write. | Pessimistic over a retry loop: contention is per account and already bounded by the rate limiter, and it keeps the lockout rule in the aggregate. |
| 2026-09-02 | **A `DomainException` thrown from a servlet filter never reaches `@RestControllerAdvice`** — filters run outside `DispatcherServlet`, so it became a container 500. Filters now hand the exception to `handlerExceptionResolver`. | Applies to every future filter, which is why it is written down rather than fixed quietly. |
| 2026-09-02 | **CORS was declared and never configured.** `.cors(withDefaults())` with no `CorsConfigurationSource` bean is a no-op, and `CORS_ORIGINS` sat in `.env.example` unused. Now an explicit allow-list, never `*`, with `ETag` exposed so `If-Match` round-trips work from a browser. | A call that reads as a control and does nothing is worse than its absence. |
| 2026-09-02 | **No rate limit on `/auth`.** BCrypt cost 12 is ~250ms of CPU per attempt, and `AuthenticationService` pays it even for a username that does not exist so a miss cannot be timed — together making login the cheapest way to exhaust every core from outside, unauthenticated. Added `AuthRateLimiter` (fixed window, per address, bounded map). | Account lockout protects one account; it does nothing about spraying one password across thousands of usernames, and nothing about load. |
| 2026-09-02 | **`Account.lockExpired()` failed open** — a `LOCKED` row with a null `locked_until` read as unlocked. Now fails closed. | Unreachable through any code path here, and exactly what a repair script or partial restore produces. |
| 2026-09-02 | **`identity/internal/service` held 13 files of four different kinds.** `TokenHashing` moved to `internal/security`, `PrivilegeRules` to `internal/domain` as plain statics with no Spring. | CLAUDE.md: one package, one kind of thing. Authorization rules that can be swapped by configuration are not rules. |
| 2026-09-02 | **`TokenHashing.sha256(null)` reported a JVM crypto fault.** A `catch (Exception)` caught the NPE and re-threw `IllegalStateException("SHA-256 unavailable")` — false, unmapped, and therefore a 500 that sends a reader hunting a problem that does not exist. Catch narrowed to `NoSuchAlgorithmException`; null rejected explicitly. | A broad catch around code that fails for one known reason will eventually relabel a different one. |
| 2026-09-02 | **`RefreshTokenService` now guards its own inputs.** `rotate`, `issue`, `revoke` and `revokeSession` are public methods whose null checks lived one class away in `AuthenticationService`. | An invariant enforced in a caller is one the next caller will not know about. A missing token now answers exactly as an invented one does, so "blank" and "not real" are not distinguishable. |
| 2026-09-02 | **`NullPointerException` no longer maps to 400.** It shared a handler with `IllegalArgumentException`, so a server defect was reported to the caller as their mistake, logged at WARN, and `e.getMessage()` was echoed — leaking helpful-NPE text like `Cannot invoke "String.length()" because "<local3>" is null`, undoing `include-message: never`. Now 500, logged at ERROR, opaque body. | `IllegalArgumentException` from an aggregate genuinely is bad input and keeps its 400 and its message; the two cases never belonged together. |
| 2026-09-02 | **`org.springframework.lang.NonNull` does not exist in Spring Framework 7** — removed for JSpecify. Both servlet filters imported it. Switched to `org.jspecify.annotations.NonNull`. | It surfaced only as an ECJ "Unresolved compilation problem" at test runtime, not as a compile failure — worth knowing for the next Boot 4 migration surprise. |

### 2026-09-02 — production-readiness audit

Independent review of `platform`, `identity` and `organization`. Findings proved by running code
where the claim was behavioural; each fix carries a regression test, and each test was checked by
mutating the fix and watching it go red.

| Date | Decision | Why |
|---|---|---|
| 2026-09-02 | **An account belongs to exactly one organization** (`V4`, `identity.account.organization_id`, NOT NULL, immutable). | Every administrative endpoint checked `USER_MANAGE` against an `organizationId` the caller supplied, then acted on an `accountId` the caller also supplied, with nothing relating the two — so an administrator of one organization could reset another organization's super admin's password. The permission check was real; it guarded the wrong noun. A person working for two organizations gets two accounts, which is the human's stated model and the stronger arrangement anyway. |
| 2026-09-02 | **The `If-Match` version is compared inside the writing transaction**, not in an earlier read-only one. `ETag.verify` deleted; services take `expectedVersion`; `AuditableEntity.requireVersion` does the check. | The controllers read the record in one transaction to compare the version, then called a service that opened a second transaction and loaded it again — so `@Version` compared the row against the copy it had just read and could never conflict. Two administrators editing one role both succeeded and the later write silently discarded the earlier. `ETag`'s javadoc claimed `@Version` "is what actually decides"; on that path it decided nothing. All four `PUT`s were affected. |
| 2026-09-02 | **Spring's own status-carrying exceptions are handled, not swallowed.** 405/415/406/404 map to themselves; anything else implementing `ErrorResponse` with a 4xx keeps its status and is logged at WARN. | `@ExceptionHandler(Exception.class)` outranked Spring's handling, so `GET /api/v1/auth/login` answered **500** with an ERROR-level stack trace. `/api/v1/auth/**` is `permitAll`, making that an anonymous log-flood tool, and a 500 tells a well-behaved client to retry something that can never succeed. Measured before the fix: 405→500, 415→500, wrong-method DELETE→500. |
| 2026-09-02 | **401 and 403 from the security chain carry the error body** (`ApiAuthenticationEntryPoint`), with `WWW-Authenticate` and `no-store`. | The filter chain rejects before the `DispatcherServlet`, so `@RestControllerAdvice` never saw these. `HttpStatusEntryPoint` answered a bare 401 with an empty body — no `code`, no `correlationId`, nothing for a client that branches on the shape every other endpoint returns. |
| 2026-09-02 | **A session has an absolute lifetime** (`V4`, `refresh_token.family_started_at`; `session-max-lifetime`, default 90 days). | Rotation gave each successor a fresh 30-day TTL from the moment it was minted, and the access token expires every 15 minutes, so an open client refreshed indefinitely — the session never ended. Hashing, single use, device binding and family revocation all held throughout; none of them bounds duration. A token lifted from a device the thief also controls was permanent. |
| 2026-09-02 | **`X-Forwarded-For` is trusted, but only from a recognised proxy** — `server.forward-headers-strategy: native` plus Tomcat's `remoteip` valve. | `getRemoteAddr()` behind nginx is the proxy's address, so every user shared one rate-limit bucket: 20 login attempts a minute for the whole deployment, exhaustible by any single client. NATIVE rather than FRAMEWORK because Spring's `ForwardedHeaderFilter` trusts the header from anybody — if the application is ever reachable directly, a caller sets it themselves and gets a fresh bucket per request, which is worse than no limiter. |
| 2026-09-02 | **The rate limiter fails closed when full.** At the ceiling it refuses untracked keys instead of calling `windows.clear()`. | The map's keys are attacker-influenced, so `clear()` was a reset button an attacker could press by spraying from enough addresses — after which every counter was zero. The safety valve handed out what the limiter exists to withhold. |
| 2026-09-02 | **The privilege subset rule is scope-aware on assignment** (`PrivilegeRules.requireHeldAtScope`). Role creation keeps the flat check. | `permissionCodes()` is every code held *in any scope*, so a flat `containsAll` enforced "you cannot grant a permission you do not hold **somewhere**" while reading as "…that you do not hold". An actor with `ROLE_ASSIGN` organization-wide and one permission at their own branch could grant it at every other branch. Creation grants nothing, so the flat rule is right there; assignment is where a permission acquires a location. |
| 2026-09-02 | **Out-of-scope assignment revoke answers 404, not 403.** | A fake id gave 404 `IDENTITY.ASSIGNMENT_NOT_FOUND`, a real one outside the caller's scope gave 403 `COMMON.FORBIDDEN` — so `DELETE` against a guessed id said whether the grant existed. Rule 16. |
| 2026-09-02 | **The generated catalogs are verified, not rewritten.** `GeneratedDoc` writes to `target/` and compares; `-Ddocs.write=true` updates the tracked file. | `Files.writeString(out, md)` followed by `assertThat(out).exists()` is an assertion that cannot fail, and it made `mvn verify` silently discard uncommitted edits to tracked files — which happened twice in one afternoon to the same hand-written note. |
| 2026-09-02 | **Dead refresh tokens are pruned** (`SessionPruner`, hourly, retention 30 days). Deleted only once both dead and old. | Nothing ever deleted from `refresh_token`: it grows with traffic, not headcount. A recently revoked row is kept because it is the evidence reuse detection points at when explaining a theft, and that is read days later. |
| 2026-09-02 | **`GET /api/v1/users` is scoped, ordered and bounded.** | It was `findAll()`: every account in the deployment, unordered, unlimited, behind the admin screen's default load. Cursor pagination (spec §13.1) is still owed across the API. |
| 2026-09-02 | **Scope ancestors are resolved lazily** — exact grant checked first. | `ancestorsOf()` is a database read for BRANCH and WAREHOUSE, and it ran on every check even when the caller held the permission at that exact scope. On the inventory paths ahead that is one avoidable query per line. |
| 2026-09-02 | **The correlation id appears in the production log pattern.** | It was in the `dev` pattern only. Every error body says "quote the correlationId"; in production there was nothing to quote it against. |
| 2026-09-02 | **Removed: `IDENTITY.AUDIT_READ`, `Role.isWithin`, `RefreshToken.replacedBy`, `Account.rename`, two repository methods.** Corrected the `getTokenHash` comment claiming an access level it does not have. | `AUDIT_READ` synced as live and was checked by nothing, so a role could grant it and it would silently do nothing. `Role.isWithin` had zero callers and a comment claiming the subset rule was enforced there "so it cannot be skipped". A comment asserting a guarantee that does not exist is worse than no comment — guide §6.5. |

**Still open, deliberately.** Roles are not organization-bound: `identity.role.code` is globally
unique, the table has no `organization_id`, and `RoleService.create(organizationId, …)` accepts an
organization and never stores it — so a role built for one organization is assignable in another.
The human has said roles *should* be organization-bound. Not changed here because it raises its own
question (what `SUPER_ADMIN`, a system role belonging to no organization, becomes) and deserves a
decision rather than one invented mid-audit. Also still owed: cursor pagination across the API, and
a scope-filtered branch/warehouse list — `listFor(organizationId)` demands organization-scope
`*_READ`, so a branch-scoped user cannot list their own branch (spec §12.2).

### 2026-09-02 — plan 03: audit log read API, Retry-After

| Date | Decision | Why |
|---|---|---|
| 2026-09-02 | **`GET /api/v1/audit-log`**, super-admin only, unscoped, cursor-paginated on `id` (UUIDv7 — already time-ordered, no new index). Filters: `actorId`, `entityType`, `entityId`. | The reason `IDENTITY.AUDIT_READ` existed and did nothing: there was no endpoint behind it. Confirmed with the human before building: single-tenant deployment, one honest answer for "who reads everyone's audit trail" — the owner — not a per-organization scope to design and defend. |
| 2026-09-02 | **`Retry-After` on `429 COMMON.RATE_LIMITED`**, computed from the caller's actual remaining window (`AuthRateLimiter.secondsUntilReset`), not a hardcoded constant. | A client had no way to know when to retry short of guessing. Verified the number is load-bearing, not decorative: a retry before the header's value elapses is still refused. |
| 2026-09-02 | **Declined:** Redis-backed distributed rate limiting, per-organization audit scoping, rate limiting beyond `/api/v1/auth/**`, self-service registration/password-reset limits. | Prompted by a generic "production-grade" hardening request that assumed a horizontally-scaled multi-tenant SaaS with a signup flow. This is one instance (`docker-compose.yml`, no replicas), single-tenant (rule: no tenant machinery), Redis is explicitly forbidden, and accounts are admin-created — no signup exists to rate-limit. Building toward the prompt's assumptions would have violated standing rules rather than hardened anything. |
| 2026-09-02 | **`AuditLogQuery` lives in a new `platform/internal/service/` package** — the module's first. | The boundary test enforces `@Transactional` only inside `internal/service`; `platform` never needed the package before because `AuditLogWriter` deliberately uses `TransactionTemplate` to get `REQUIRES_NEW` outside that convention. This is genuinely the first application service in the module, so creating the package now is the guide's "create a package when its first file exists," not premature structure. |

### 2026-09-02 — critical: SUPER_ADMIN was assignable by anyone holding ROLE_ASSIGN

| Date | Decision | Why |
|---|---|---|
| 2026-09-02 | **`PrivilegeRules.requireMayAssign` now refuses any system role to a non-super-admin**, checked ahead of every other rule. | `SUPER_ADMIN` holds zero permission rows — its bypass comes from `PrincipalLookup` matching the role's *code*, never from `role_permission`. That made it invisible to both existing guards: `grantsIdentityPermissions()` streams permission codes for an `IDENTITY.` prefix and found none; `requireHeldAtScope`'s `allMatch` ran over an empty set and was vacuously true. Proved with a temporary exploit test before fixing: an actor holding only `ROLE_ASSIGN` assigned `SUPER_ADMIN` to a third party with no exception thrown — full bypass, from the one permission whose entire job is handing out *ordinary* roles. Found while investigating whether roles should be organization-bound; independent of that question and fixed immediately rather than folded into a design that hadn't been approved yet. |

Regression: `PrivilegeEscalationIT.systemRolesCannotBeDelegated` / `.superAdminCanAssignSystemRole`, in the existing R4 nested class. Mutated and confirmed red before restoring.

### 2026-09-02 — plan 04: organization-bound roles

| Date | Decision | Why |
|---|---|---|
| 2026-09-02 | **`identity.role.organization_id`**, nullable, `NULL` = platform-wide. Borrows the shape GCP IAM custom roles and Kubernetes' `Role`/`ClusterRole` already use: a role definition carries the scope it was defined at, and may be assigned there or narrower, never elsewhere. `SUPER_ADMIN` is the one row that stays `NULL`. Two partial unique indexes replace the single global `role_code_unique` — a code is unique per organization, and separately unique among platform-wide roles. | `identity.role.code` was globally unique and `RoleService.create` took an `organizationId` used only for the permission check, never stored — a role built in one organization was assignable in any other. Asked the human whether there was a better shape than a quick patch before building one; this is the answer. |
| 2026-09-02 | **`Role.isPlatformWide()` replaces `isSystemRole()`** in the assignment guard shipped a few hours earlier the same day. | That guard was coincidentally correct — today the only platform-wide role is also the only seeded one — but asked the wrong question. `system_role` means immutable and seeded; whether a role needs a super admin to assign it is about scope, not provenance. A database CHECK keeps the two in agreement today, so this is a correction, not a behaviour change — the protection stayed continuous across it, verified by mutating the new check and confirming the original escalation tests still catch it. |
| 2026-09-02 | **`RoleService.update`/`archive`/`get` now use `requireWithin`, mirroring `UserService`.** A role outside the caller's organization, or a platform-wide role reached through an org-scoped endpoint, answers `ROLE_NOT_FOUND` — not `ROLE_IS_SYSTEM`, not `FORBIDDEN`. | Rule 16: differing codes for "not yours" and "not there" make an endpoint an oracle. `PrivilegeEscalationIT.systemRolesAreImmutable` updated accordingly — same practical guarantee, more honest signal; `SUPER_ADMIN` has no permissions to edit through this path regardless. |
| 2026-09-02 | **`RoleAssignmentService.assign` checks `role.isPlatformWide() \|\| role.belongsTo(targetOrganization)`** against the organization already resolved from the assignment's scope. | Closes the actual hole this plan exists for: a role from organization A assignable in organization B. Same `ROLE_NOT_FOUND` code as a role that does not exist — the service never reveals that a role from another organization exists. |

Regression: `OrganizationBoundRolesIT` (7 tests — cross-organization refusal, same-organization success, platform-wide universality, uniqueness both ways, listing scope, invisibility through `get`). Every new guard mutated and confirmed red before restoring; the original SUPER_ADMIN-escalation tests re-verified red under the renamed mechanism too.

### 2026-09-03 — branch and warehouse list scope

| Date | Decision | Why |
|---|---|---|
| 2026-09-03 | **`BranchService.listFor` and `WarehouseService.listFor` filter per row instead of demanding org-wide read up front.** Both used `authorization.require(*_READ, organization scope)`, which refused anyone holding the permission only at their own branch or warehouse — the ordinary case — with a flat 403. Now each row is checked with `authorization.has(*_READ, ScopeRef.branch/warehouse(id))` and only the visible ones are returned; scope inheritance means an organization-wide grant still sees everything. | `BranchIsolationIT.cannotListTheWholeOrganization` had encoded the bug as the expected behaviour (asserting 403) — its own comment described the real property correctly ("refusing direct reads while letting the list return everything would make the direct-read rule pointless") without noticing a blanket refusal over-corrected the same problem from the other side. Renamed to `listShowsOnlyTheBranchHeld`, now asserting 200 with exactly the held branch. `WarehouseService` had the identical defect and no test at all, positive or negative — `WarehouseIsolationIT` is new. |

Regression: `BranchIsolationIT` (rewritten test, 9 total), `WarehouseIsolationIT` (new, 4 tests). Both filters mutated to unfiltered and confirmed red before restoring.

### 2026-09-03 — migrations consolidated, pre-launch

| Date | Decision | Why |
|---|---|---|
| 2026-09-03 | **`V6__account_organization.sql`, `V7__refresh_token_family_start.sql` and `V8__organization_bound_roles.sql` folded into `V4__identity.sql`; all three deleted.** Each existed purely to `ALTER` a table `V4` had already created, with a backfill (`UPDATE` + infer-from-assignments + `RAISE EXCEPTION` guard) that only existed because the ALTER might have run against a database already holding data. Nothing does — nothing is in production. `organization_id`, `family_started_at` and the role's partial unique indexes are now written directly into the `CREATE TABLE` statements; no backfill logic exists at all. Sequence is now `V1`–`V5`, contiguous, no gap. | Requested directly: audit the migrations for the create-then-alter-the-same-table pattern and fold it, since a pre-launch system with no real data has nothing to preserve a migration path for. `V5__seed_identity.sql`'s `ON CONFLICT (code)` needed updating to name the partial index's predicate explicitly — a bare `ON CONFLICT (code)` stopped matching once the plain `UNIQUE(code)` constraint moved into the two partial indexes at `CREATE` time instead of being added and dropped by a later `ALTER`. |
| 2026-09-03 | **`IdentitySchemaIT.deviceBindingIsRequired` now supplies `family_started_at` explicitly.** | Consolidating into one `CREATE TABLE` let columns be reordered for readability — `family_started_at` now sits before `device_id_hash` — which changed which `NOT NULL` violation Postgres reports first when a test omits two required columns at once. Not a schema defect: `family_started_at`'s own requirement already has its own test (`familyStartIsRequired`). Fixed by isolating the property this test actually claims to check. |

Every local Postgres container was removed and rebuilt from empty before verifying — `docker rm -f` on the reused Testcontainers instance, `mvn clean verify` against a fresh one. 458 tests green, migrations `V1`–`V5` applying in order with no history to conflict with.

### 2026-09-03 — database audit: one real N+1, everything else measured sound

| Date | Decision | Why |
|---|---|---|
| 2026-09-03 | **`BranchService.listFor` / `WarehouseService.listFor` check the organization-wide grant once, before falling back to a per-row check that costs no further query.** Measured before the fix: an org-wide admin listing 10 branches cost 11 queries — the per-row `authorization.has(..., ScopeRef.branch(id))` call misses the exact-scope match for an org-level grant and falls through to `ancestorsOf`, a database read resolving each branch's owning organization, even though every row already belongs to the one organization `listFor` was called with. | Self-inflicted: introduced by the branch/warehouse list-scope fix earlier the same day (correctness fix, unmeasured performance cost). Caught during a database audit prompted directly, verified by Hibernate statistics (`ListScopeQueryCountIT`) before and after — 10 branches now costs exactly 1 query for an org-wide admin, 1 for a branch-scoped one. Both counts asserted, not estimated; the fix mutated back to the old shape and confirmed the tests go red. `OrganizationService.findAll` uses the identical per-row `has()` pattern and is **not** affected — `ORGANIZATION`-type scope has no ancestor to resolve, ever, so its per-row check never touches the database regardless of grant level. |

Rest of the audit (FK indexing, JSONB bounds, connection pool, tenant-isolation query patterns, soft-delete, cascade behaviour) checked and found sound for what exists today — Phase 1 only (`platform`, `identity`, `organization`); Phase 3's ledgers don't exist yet, so most of a generic database-audit checklist (composite indexes for high-frequency business queries, audit-table partitioning, keyset pagination at scale) has no real table to apply to. Recorded in full in the session transcript rather than repeated here; nothing else changed.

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

- **Your note, moved.** It was appended by hand to `docs/api/permission-catalog.md`, which is a
  generated file — `mvn verify` overwrote it twice on 2026-09-02 before the generator was changed
  to verify rather than rewrite. Kept verbatim:

  > rate limit plus audit log industry standurd java spring boot exception handeling

  All three are addressed in the 2026-09-02 audit entries below the decision log: the rate limiter
  is proxy-aware and fails closed, the audit log is written in `REQUIRES_NEW` so a rejection cannot
  roll it back, and the exception handler no longer turns Spring's own 405/415/404 into 500s.
- `docker-compose.yml` and `Dockerfile` are currently in `.gitignore` and therefore untracked. Probably wrong — compose is normally tracked, `.env` is the part that stays secret.
- If the schedule slips, slip **Sales**, not the ledger tests.
- Reconciliation drift (test 2) is the alert that matters most in production. Wire it to something that pages you.
