# Implementation guide

How a module is shaped, how it connects to the rest, and what to check before and after writing it.

`CLAUDE.md` holds the rules. This document holds the **reasoning and the mechanics** — the things
you need to have read once before starting a module, and the trap list you want in front of you
while writing one. Every trap in §6 is a defect that actually shipped into this repository and was
found later; none of them failed the build at the time.

**Reading order for a new module:** §1 → §2 → §5, write the plan, then §6 while coding, then §7
before calling it done.

---

## 1. The shape of a module

```
<module>/
├── package-info.java          what this module owns, in two sentences
├── api/                       PUBLISHED. Another module may import only this.
│   ├── query/                 published READ operations. The name is load-bearing — see below.
│   ├── command/               published WRITE operations, and the records they take
│   ├── view/                  records queries return. Never entities.
│   ├── type/                  published vocabulary (enums)
│   └── event/                 events other modules consume
└── internal/                  module-private. The boundary test fails on any outside import.
    ├── domain/                aggregates, value objects, stateless policy classes
    │   └── event/             domain events an aggregate raises about itself
    ├── error/                 the module's ErrorCode enum — exactly one file
    ├── permission/            the module's Permission enum + its PermissionCatalog bean
    ├── persistence/           Spring Data repositories
    ├── security/              this module's implementations of platform/api/security contracts
    ├── service/               THE TRANSACTION BOUNDARY. @Transactional lives here and nowhere else.
    │   └── command/           command records — the input side of a service method
    ├── listener/              handlers for events, this module's or another's. After commit.
    ├── job/                   scheduled work — sweeps, pollers, reconciliation
    └── web/                   controllers
        ├── request/           request records (Bean Validation lives here)
        └── view/              response records — only if the module publishes no api/view
```

**`api/query` is read-only, and that is not a style preference.** Spec §5.1 has `inventory`
publishing `StockLedger` (post/reverse) and `ReservationService`, and `accounting` publishing
`PostingService` — those are **writes**, called synchronously inside the caller's transaction
because §10.3 requires them to be able to fail the command. A write in a package named `query` is a
name asserting something untrue, which is its own §6.5 defect. Published writes go in
`api/command/`, together with the records they accept (`MovementCommand`, `JournalCommand`) — a
command interface and its parameter type are one contract, not two kinds of thing.

### What goes where, and what must not

| Package | Holds | Never holds |
|---|---|---|
| `api/query` | read-only interfaces other modules call | any operation that writes |
| `api/command` | write interfaces + the records they take | anything a caller may invoke without a transaction of its own |
| `api/view` | records | logic beyond a static `of(...)` mapper |
| `internal/domain` | aggregates with **behaviour**, value types, stateless rule classes | Spring annotations other than JPA; repositories; HTTP |
| `internal/error` | one enum implementing `ErrorCode` | a second file |
| `internal/permission` | one enum + one `@Component` catalog | permission checks |
| `internal/persistence` | repository interfaces | business rules; `@Transactional` |
| `internal/security` | implementations of `platform.api.security` contracts | `@Transactional` (delegate to a service instead) |
| `internal/guard` | implementations of `platform.api.guard` contracts — a read-only answer about this module's own data, given to another module's command | writes; `@Transactional`; authorization |
| `internal/service` | application services — one command, one method, one transaction | SPI adapters; utilities; policy classes |
| `internal/settings` | the module's **settings declarations** (constants of `SettingDefinition`) and the one bean that offers them (§2.7) | the module's own business rules - a setting is a choice, never an invariant |
| `internal/listener` | event handlers — idempotent, keyed on event id (rule 13) | anything that enforces an invariant (rule 2) |
| `internal/job` | scheduled sweeps and pollers | a business rule; jobs orchestrate, services decide |
| `internal/web` | controllers that map request → command → response | any rule; any `@Transactional` |

**Two rules, and the second matters more.**

1. **One package, one kind of thing.** If you cannot name a package's contents without saying
   "and", split it. `identity/internal/service` once held services, a crypto utility and a policy
   class — thirteen files of four kinds — and nobody noticed until someone read the folder.
2. **Create a package when its first file exists, never in advance.** An empty `api/event/` in a
   module that publishes nothing teaches the next reader that the structure is decoration.

**Deviate when a module is genuinely different, and say why in its plan.** `shared` is flat.
`platform` groups by mechanism (`internal/outbox`, `internal/idempotency`) because those are
independent mechanisms rather than layers of one thing.

### The one module with no `api/`

`identity` publishes nothing and nothing may import it — `ModuleBoundaryTest` asserts
`identity.mayNotBeAccessedByAnyLayer()`. Every module needs an authorization check, and `identity`
already depends on `organization` for scope assignments, so importing it back would be a cycle.
The contract lives in `platform/api/security` and `identity` implements it. Its response records
therefore live in `internal/web/view` rather than `api/view`: a wire format for its own endpoints,
not a contract anyone may call.

---

## 2. How a module connects to the rest

There are exactly **seven** ways. If you find yourself wanting an eighth, that is the moment to stop
and write it down in a plan rather than invent one. (The sixth, §2.6, was written down by plan 25; the seventh, §2.7, by plan 42.)

### 2.1 Calling another module — `api/query` and `api/command`

> **Who posts to the books?** The module that owns a business document posts that document's journal entry (`purchasing` a
> receipt, `sales` a delivery). A stock movement with no owning document — an adjustment, an in-transit write-off — is
> `inventory`'s own, so `inventory` posts it, through `StockPostingPolicy` (accounts by role) and `StockJournal` (one entry).
> Never by an event (rule 2), never from a controller.

```java
// inventory needs to know a location exists
private final LocationQuery locations;     // organization/api/query
locations.findById(locationId).filter(l -> l.status().isActive());
```

A write is the same shape, and runs inside the caller's transaction so it can fail the command:

```java
// purchasing receiving goods — must be able to reject the whole receipt
private final StockLedger stockLedger;     // inventory/api/command
stockLedger.post(new MovementCommand(...));
```

Down the dependency matrix only (spec §5.2). No cycles. The boundary test proves it.

**`api/query` methods do not authorize. The calling module does.** They are a module-to-module
contract, invoked on behalf of a caller the other module has already checked. `identity` calls
`LocationQuery.findById` to validate a scope — requiring location permissions there would mean
the authorization system needed permission to perform authorization. Where one method serves both a
controller and the published contract, **split it**: a guarded `listFor(...)` for the controller,
the unguarded published one for modules.

### 2.2 Declaring permissions — `PermissionCatalog`

One enum, one bean. That is the entire cost.

```java
public enum InventoryPermission implements Permission {
    ADJUST("INVENTORY.ADJUST", "Correct a stock quantity outside a document.");
}

@Component
class InventoryPermissionCatalog implements PermissionCatalog {
    @Override public Collection<? extends Permission> permissions() {
        return List.of(InventoryPermission.values());
    }
}
```

`PermissionSyncService` copies them into `identity.permission` at startup. Codes are
`MODULE.ACTION`, the prefix must match the declaring package, and **codes are globally unique** —
grants match by *string*, so a duplicate across modules means one module's grant satisfies another
module's check. `PermissionCatalogTest` is the guard.

### 2.3 Checking permissions — `AuthorizationService`

```java
authorization.require(InventoryPermission.ADJUST, ScopeRef.location(locationId));
```

**At the application service, never the controller.** Scheduled jobs, event handlers and import
routines never pass through a filter chain; a check in the web layer silently exempts all of them.
There is deliberately no `require(permission)` overload — scope is a required argument, so the
check cannot be written wrongly by omission.

**Out-of-scope reads return 404, not 403** — and with the *same error code* as a nonexistent id.
Matching the status alone is not enough: two responses differing only in `code` still reveal which
ids are real.

### 2.4 Owning a scope type — `ScopeHierarchy`

Only for modules that own a scope. `organization` implements it; nothing else does yet.

### 2.5 Publishing and consuming events — `api/event` + outbox

The `platform.outbox` table already exists in `V1__baseline.sql`; the poller that drains it arrives
with `inventory`, the first producer. This is V1 architecture, not a deferred idea — spec §11 and
ADR 007.

**Three distinct things, and conflating them is the usual mistake:**

| | Package | What it is |
|---|---|---|
| Domain event | `internal/domain/event/` | raised by an aggregate about itself; may never leave the module |
| Published event | `api/event/` | the contract another module consumes; a stable, past-tense fact |
| Handler | `internal/listener/` | consumes one; runs **after commit**; must be idempotent (rule 13) |

The mechanism: the producing service writes the event to `outbox` **in the same transaction** as
the state change, so either both land or neither does. A scheduled poller drains it after commit.
That is what makes "commit succeeded, publish failed, event lost" unreachable.

**Two rules, and the second is the one that has already cost us:**

**An event may not enforce an invariant.** Events carry facts about the past; they do not enforce
rules about the present. Stock reservation, credit checks and ledger posting are synchronous, in the
same transaction, because each must be able to *fail the command*.

**Nothing on a failure path can be an event.** The outbox row is written in the producing
transaction — that is what makes it durable — and the same property means a **rejected** command
publishes nothing. Spec §11.1 classifies the audit log as an async side effect; it is implemented
synchronously here for exactly this reason, because the entries that matter most describe requests
that were refused. See §6.1.

### 2.6 Letting a module veto another's command — `platform/api/guard`

Some commands are decided by one module but blocked by facts only others own: `organization` archives a
location, yet only `inventory` knows it still holds stock and only `sales` knows it has open orders. The
dependency may not point from `organization` up to them (rule 4), and an event cannot enforce it (rule 2).
So `platform/api/guard` publishes a one-method contract — `LocationArchiveGuard.blockersOf(locationId)`
returns human sentences, empty when nothing blocks — the owner of the command collects every
implementation through Spring (`ObjectProvider<LocationArchiveGuard>`), and each module that knows
something implements it in its own `internal/guard`. It is the same inverted shape as `ScopeHierarchy`
(§2.4), but for a *yes/no with reasons* rather than a lookup. A guard reads inside the caller's
transaction, never writes, never authorizes, and never throws: it answers, the command refuses
(`LOCATION.IN_USE`, naming the blockers). Add a guard contract per command that needs one; do not
generalize.

### 2.7 Letting a business configure a module — `platform/api/settings`

A tunable value - when the week starts, how many days before expiry counts as "near", whether an approval is needed above an
amount - is never a constant and never a per-module table: it is a **setting** (plan 42, "configured, not modified"). The module
declares it as a `SettingDefinition` constant in `internal/settings` (key `module.area.name`, type with constraints, default,
allowed kinds of place, label and help, the module's own read and manage permissions), offers it through a `SettingsCatalog`
bean, and reads the effective value with `Settings.get(definition, scope)`. The platform stores values **per organization**,
resolves location → org unit → organization → default, validates and audits every change, and serves `GET/PUT/DELETE
/api/v1/settings` - so a new setting appears in the API, the generated `docs/core/api/settings-catalog.md` and the admin screen with
no platform change. Same collected-contribution shape as `PermissionCatalog` (§2.2). Never a setting: an invariant, a security
rule, anything that would let a business weaken what the ledger or authorization guarantees.

---

## 3. The principles, and what each one is actually protecting

| Principle | Protects against |
|---|---|
| A balance is never a stored field on master data | Two writable sources of truth for one number, which drift |
| Ledgers are append-only, enforced by trigger | A correction that erases what it corrected |
| One command = one service method = one transaction | Half-applied business operations |
| Rich aggregates, not anemic ones | Rules scattered across transaction scripts, then duplicated |
| Authorization = permission **and** scope | Cross-location data leaks — the specific hazard of this system |
| Entities never leave a controller | Lazy-loading in the serialiser; accidental field exposure |
| One `DomainException`, many `ErrorCode`s | Half the failures having codes and half not |
| Every mutable aggregate root has `@Version` | Lost updates |
| Money is `BigDecimal`, quantity is `NUMERIC(19,6)` | Silent rounding in money |

**The enforcement layer is the point.** Every failure in the previous codebase's audit was a
documented convention that nothing checked. Prefer a mechanism to a rule: a database trigger over a
code comment, a boundary test over a review note, a measured query count over an assumption.

---

## 4. Before you write any code

1. **Read `docs/core/PROGRESS.md`.** It says what phase we are in and what is next.
2. **Read the spec section for the area.** `docs/core/architecture/02-architecture-specification.md`.
3. **Write a plan** to `docs/core/plans/NN-<name>.md` and **stop for approval.** No approved plan means
   the next action is to write one, not to start coding.
4. **Decide the schema first.** Tables, columns, constraints, indexes — the DDL shape. Getting the
   grain wrong (batch, occurred_at, scope) is the one mistake a migration cannot cheaply fix.
5. **List which of the nine mandatory tests this module touches**, and write those first if the
   module owns a ledger.

---

## 5. While you write it — the order that works

1. **Migration.** Constraints included, not "added later". A `CHECK` written now is free; one
   written after there is data is a data-cleaning exercise. **Before launch, change an existing table by
   editing its module's migration in place** — as if it had always been that way: no `ALTER`, no rename,
   no backfill (nothing is deployed, so there is no data to carry). A new file is only for something
   genuinely new (a new module, a new feature's own tables); name it `V<n>__<what>.sql` and run
   `ls core/src/main/resources/db/migration/` before choosing `n` — all modules share one version
   namespace, and Flyway fails on a duplicate. Gaps are fine: there is no `V4`, because that change was
   folded into `V2` before anything had run in production. Local databases are rebuilt after an
   in-place edit (the checksum changes).
2. **Aggregate**, with the rules as methods. No service yet.
3. **Unit tests for the aggregate.** Before the persistence, before the endpoint. `Account` shipped
   with none, and its lockout logic — the security core of that module — was uncovered until an
   audit noticed.
4. **Repository**, then **service** (the transaction boundary), then **controller**.
5. **Integration test against real Postgres**, asserting what the database *refuses*.
6. **Then** run the auditor (§8).

---

## 6. Traps — every one of these shipped here and was found later

None of these failed the build. They are ordered by how much damage they did.

### 6.1 Spring

**Self-invocation defeats `@Transactional`.** A `@Transactional` method called from another method
of the *same object* is not intercepted — Spring's proxy only wraps calls arriving from outside.
`PermissionSyncService.syncOnStartup()` called `this.sync()`, so the startup sync ran with no
transaction and took the whole context down. **Cross a bean boundary or annotate the entry point.**

**A write that must survive a rejection needs its own transaction.** Three separate bugs here, all
identical in shape: the failed-login counter, refresh-token family revocation, and audit entries
were each written and then rolled back by the exception that rejected the request. The log said the
work was done; the row said otherwise. **Use `REQUIRES_NEW` on a separate bean** —
`SessionRevocations`, `LoginAttempts`, `AuditLogWriter` are the patterns.

**A rolled-back transaction publishes nothing.** The outbox row is written inside the producing
transaction, which is what makes it durable — and the same property means a command that *throws*
publishes no event at all. So **anything that must be recorded on a failure path cannot be an
event.** Spec §11.1 classifies the audit log as an async side effect; it is synchronous here
because the entries that matter most — denied permission, failed sign-in, detected token reuse —
all sit on paths that end in a `throw`. As an event, every one of them would have vanished, leaving
a log of every success and no trace of any attack. Before making anything an event, ask what happens
to it when the command is rejected.

**A scheduled job and an event handler have no `SecurityContext`.** No HTTP request means
`authorization.current()` throws and `require(...)` denies — so the outbox poller, the reservation
expiry sweep and the reconciliation job cannot call a service that checks permissions without
establishing a principal first. Decide deliberately: a system principal, or a documented reason the
work needs no check. This is also why authorization lives in the application service and never in a
filter — a job reaches the service directly and a web-layer check would silently exempt it.

**An exception thrown in a servlet filter never reaches `@RestControllerAdvice`.** Filters run
outside `DispatcherServlet`, so it becomes a container 500. **Hand it to
`@Qualifier("handlerExceptionResolver") HandlerExceptionResolver`** instead.

**`@DynamicPropertySource` outranks `@TestPropertySource`**, and a base class's runs before — and
wins over — a subclass's. A test cannot lower a property its base class raised.

**Never create `core/src/test/resources/application.yaml`** unless you mean to replace the main one
entirely. The test classpath shadows it.

### 6.2 JPA

**An eager `@ElementCollection` is an N+1.** `findAllById` on an entity with one costs an extra
select *per row*. Measured 4 queries for one role and 13 for ten — on a path that runs on every
authenticated request. **Use an explicit `LEFT JOIN FETCH`**, and write a test asserting the query
count does not grow with the collection size. Hibernate statistics make this measurable:
`sessionFactory.getStatistics().getPrepareStatementCount()`.

**Read-check-write is a lost update.** Rotation read a token, checked it was unspent, then wrote —
and two concurrent callers both passed the check. **Use a conditional `UPDATE ... WHERE`** and act
on the row count, or take a pessimistic lock. Prefer the conditional update when a lock could be
re-entered from a `REQUIRES_NEW` transaction, which deadlocks.

**`@Version` collisions surface as the wrong error.** Parallel failed logins threw
`ObjectOptimisticLockingFailureException` — a 412 where a 401 belonged — and the losing attempt was
never counted, making lockout avoidable by guessing in parallel. **Serialise the write** or handle
the collision explicitly.

**An immutable row should not extend `AuditableEntity`.** `updated_at`, `updated_by` and `@Version`
on a never-updated row advertise an update path that must not exist — and Hibernate will fail
schema validation against a table that correctly lacks the columns.

### 6.3 Error handling

**A broad `catch (Exception)` will eventually relabel a different failure.**
`TokenHashing.sha256(null)` threw NPE, which a broad catch re-threw as
`IllegalStateException("SHA-256 unavailable")` — false, unmapped, therefore a 500, and it sends the
reader hunting a JVM fault that does not exist. **Catch the one exception the code can actually
throw.** The single exception: a security check that must fail closed.

**`NullPointerException` is a defect, not bad input.** It shared a handler with
`IllegalArgumentException`, so a server bug was reported as the caller's mistake, logged at WARN,
and `e.getMessage()` was echoed — leaking helpful-NPE text like
`Cannot invoke "String.length()" because "<local3>" is null`. **NPE → 500, opaque, logged at ERROR.**

**Guard a public method's inputs in that method.** An invariant enforced one class away is one the
next caller will not know about.

### 6.4 Boot 4 / Spring 7 / Java 25

- Autoconfiguration is **split per technology**: `spring-boot-starter-flyway`,
  `spring-boot-starter-jackson`. `flyway-core` alone means migrations silently never run.
- Jackson is **3.x** at `tools.jackson`. `asText()`/`isTextual()` are deprecated →
  `asString()`/`isString()`, and `stringValue()` is the strict form that refuses to coerce — prefer
  it in tests, because `asText()` on a JSON `null` returns the *string* `"null"` and can make an
  assertion pass vacuously.
- `spring-security-oauth2-jose` is **not transitive** from `starter-security`.
- **`org.springframework.lang.NonNull` no longer exists** — use `org.jspecify.annotations.NonNull`.
- The IDE compiles with **ECJ**, the build with **javac**. ECJ reports null-analysis and unresolved
  types that javac accepts. **The IDE Problems panel catches a real class of defect the build does
  not — read it.**
- Never `char(n)` in Postgres: it is `bpchar`, space-padded, and Hibernate rejects it against
  `String`. Use `varchar` + `CHECK`.

### 6.5 Comments

**Three defects in this repository were comments asserting things that were not true** — a package
that never existed, a disabled test that was never written, a security pin described as load-bearing
when it was redundant. Green tests do not catch these. **If a comment claims something exists,
check that it does.**

---

## 7. Before you call a module done

- [ ] `./mvnw clean verify` green from a **fresh database** (`make fresh`)
- [ ] Every `api/query` method has a test, seeded with **raw SQL** — a fixture built by the code
      under test can agree with a buggy implementation and pass
- [ ] Every aggregate rule has a unit test that fails when the rule is deleted — **verify by
      deleting it**
- [ ] Query count measured on any path that runs per request
- [ ] Concurrency considered for every read-check-write
- [ ] Permissions declared, catalog bean registered, codes in `docs/core/api/permission-catalog.md`
- [ ] Error codes in `docs/core/api/error-catalog.md`, each with a description written for a caller
- [ ] No new `@Transactional` outside `internal/service`
- [ ] `docs/core/PROGRESS.md` updated — slice checked off, decisions recorded
- [ ] Manual verification steps written down and actually run
- [ ] **Both auditors run and their findings resolved** (§8) — this list is the quick-glance
      version of `docs/core/DEFINITION_OF_DONE.md`, which the second auditor checks in full

---

## 8. The auditors

After each module, ask for an auditor by name:

> *"audit the identity module with the module-auditor agent"*
> *"run the definition-of-done-auditor against the catalog module"*

**There is no list to browse, and looking for one wastes time.** `/agents` is a stub that only
points at the directory. `/list-agents` shows other Claude **sessions** — your other terminals,
Remote Control, cloud — which are conversations you can message, not agent definitions. A subagent
never appears there. You invoke one by asking for it by name.

A newly written `.claude/agents/*.md` is picked up without restarting, though not always instantly.
If the first request says the agent is unknown, wait a moment and ask again.

**Two auditors, two different jobs:**

- `.claude/agents/module-auditor.md` hunts for defects and ranks them by severity — concurrency,
  N+1, transaction traps, null safety, false comments, package cohesion, tests that assert nothing.
  It reviews against §6 specifically, and is instructed to **measure rather than assume** — query
  counts, concurrency, mutation-testing the claims a test makes.
- `.claude/agents/definition-of-done-auditor.md` is written project-agnostic (portable to any
  codebase) and carries its own full checklist inline — **scope completeness against the module's
  own plan and its fit against the module map/context diagram first**, then folder structure, DDD,
  code quality, concurrency, performance, reliability, security, observability, API readiness,
  testing, docs. In this repo it additionally discovers and layers in `docs/core/DEFINITION_OF_DONE.md`
  (this project's own §1 table, numbered rules, and other specifics) on top of its baseline. Broader
  and more
  mechanical than the module-auditor: it reports which boxes are ticked, which are not, and which
  are marked not-applicable with a reason — rather than free-form findings.

Both are instructed to **measure rather than assume**, and both have been wrong before (the
module-auditor once reported a missing `@Component` that was present on the line above the one it
quoted). **Verify each finding before acting on it, and say so when one does not hold.**
