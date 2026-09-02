# Oakebase

Single-tenant, multi-branch ERP. Spring Boot 4.1.1 · Java 25 · PostgreSQL 18.
One deployment per business, configured not modified. Solo developer.

**Full design:** `docs/architecture/02-architecture-specification.md` — authoritative, read the section before implementing its area.
**Current state:** `docs/PROGRESS.md` — read this first every session.

---

## Non-negotiable rules

Violating any of these is a bug, not a style preference.

Each rule is tagged with what actually enforces it **today**, not what should:

`[test]` the build fails · `[db]` the database refuses · `[config]` a setting prevents it ·
`[review]` nothing checks it — only care does · `[plan NN]` a test arrives with that slice

Keep these tags honest. A rule marked `[test]` that no test covers is worse than one marked
`[review]`, because it buys false confidence.

1. `[review]` **A balance is never a stored field on a master-data entity.** No `product.quantity`, no `partner.balance`. Quantities live in the stock ledger, money in the general ledger.
2. `[review]` **An event may not enforce an invariant.** Stock reservation, credit checks and ledger posting are synchronous, in the same transaction. Events are for audit, notifications, read models, integrations.
3. `[db]` **Ledgers are append-only.** `journal_entry`, `journal_line`, `stock_movement`, `audit_log`, `payment_allocation` — `UPDATE` and `DELETE` are blocked by the `platform.forbid_mutation()` trigger, which binds every role including the owner. Corrections are reversing entries.
4. `[test]` **A module imports another module's `api/` package and nothing else.** Never `internal/`, never its tables.
5. `[test]` **`@Transactional` only in `internal/service`.** Not on controllers, not on repositories, not on aggregates.
6. `[review]` **One command = one application service method = one transaction.**
7. `[review]` **Every mutable aggregate root carries `@Version`.**
8. `[test]` **Money is `BigDecimal` / `NUMERIC(19,4)`. Quantity is `NUMERIC(19,6)`.** Never `double`, never `float`. *(The test covers fields; method signatures are review.)*
8a. `[review]` **Every document and every ledger movement carries `occurred_at`.** Reports, ledgers and period filtering use it; `created_at` is for audit. Collapsing them makes month-close and back-dated entries impossible.
9. `[config]` **All schema through Flyway.** `ddl-auto` stays `validate` forever.
10. `[review]` **Entities are never exposed by controllers.** DTOs are records.
11. `[plan 02]` **Authorization checks permission AND scope**, at the application service boundary — never only in a controller.
12. `[plan 03]` **Every state-changing endpoint accepts `Idempotency-Key`.**
13. `[review]` **Every event handler is idempotent.** Delivery is at-least-once.
14. `[review]` **No secret in any committed file.** No hardcoded fallback signing secret — absent secret means refuse to start.
15. `[plan 02]` **Out-of-scope entities return 404, not 403.** A 403 confirms the record exists.
16. `[review]` **Rich aggregates, not anemic ones.** Business rules live in aggregate methods. Services orchestrate and own the transaction; they do not contain the rules.

---

## Module map

```
shared      value types (Money, Quantity). Depends on nothing.
platform    errors · idempotency · audit · sequences · events · security
identity    users · roles · permissions · scope assignments      → organization
            implements platform's AuthorizationService; NO module imports identity directly
organization  organization · branch · warehouse
catalog     product · category · UoM · tax code · price
partner     party + CUSTOMER/SUPPLIER roles
inventory   stock ledger · balances · reservations · batches      → catalog, organization
accounting  chart of accounts · periods · journal · AR/AP         → organization
purchasing  PO → GRN → bill → payment                             → inventory, accounting, catalog, partner
sales       SO → delivery → invoice → receipt                     → inventory, accounting, catalog, partner
```

Dependencies flow **down only**. `purchasing` and `sales` never reference each other. No cycles — the boundary test proves it.

**Authorization is inverted.** Every module checks permissions, and `identity` already depends on
`organization` for scope assignments — so importing `identity` back would be a cycle. The contract
(`AuthorizationService`, `CurrentUser`, `Permission`, `ScopeRef`) lives in `platform/api/security`;
`identity` implements it. A module calls `authorization.require(...)` and never learns that
`identity` exists.

**Never name a package `interface`** — reserved word. Use `web` for HTTP, `api` for the published contract.

---

## Module template

`organization` is the reference implementation. Copy its shape; do not copy it blindly.

```
<module>/
├── api/                       published. The boundary test fails on any import of internal.
│   ├── query/                 operations other modules may call — read-only by design
│   ├── view/                  records those return. Never entities.
│   ├── type/                  published vocabulary (enums)
│   └── event/                 domain events, if the module publishes any
└── internal/
    ├── domain/                aggregates — where the business rules live
    ├── error/                 the module's ErrorCode enum (exactly one file)
    ├── permission/            the module's Permission enum + its PermissionCatalog bean
    ├── persistence/           repositories
    ├── security/              this module's implementations of platform/api/security contracts
    ├── service/               the transaction boundary. @Transactional lives here and nowhere else.
    │   └── command/           command records
    └── web/                   controllers
        ├── request/           request records
        └── view/              response records — only when the module publishes no api/view
```

**`internal/security/` is where a module implements a published contract**, never `internal/service/`.
`ScopeHierarchy`, `PrincipalResolver`, `AuthorizationService` are ports owned by `platform`; a
module's implementation of one is an adapter, not an application service, and mixing the two is how
`internal/service/` becomes a folder holding "services and some other things". When an adapter needs
a transaction, it delegates to a service — the adapter says *which realm it answers for*, the
service does the work and owns `@Transactional`. `identity` does exactly this:
`internal/security/IdentityPrincipalResolver` → `internal/service/PrincipalLookup`.

**`identity` has no `api/`, and that is the one deliberate exception.** Every module needs an
authorization check, and `identity` already depends on `organization` for scope assignments — so a
business module importing `identity` back would be a cycle. The contract lives in
`platform/api/security` and `identity` implements it; the boundary test asserts
`identity.mayNotBeAccessedByAnyLayer()`. Its response records therefore live in
`internal/web/view` rather than `api/view`: they are a wire format for its own endpoints, not a
contract anyone may call. `identity/package-info.java` says all of this — read it before assuming
something is missing.

**Two rules, and the second matters more:**

1. **One package, one kind of thing.** A folder holding services contains services. If you cannot
   name what is in a package without saying "and", it needs splitting.
2. **Create a package when its first file exists — never in advance.** An empty `api/event/` in a
   module that publishes nothing is ceremony, and ceremony teaches the next reader that the
   structure is decoration rather than meaning. `organization` has no `api/event/` because nothing
   downstream reacts to a branch being renamed.

**Deviate when the module is genuinely different, and say why in its plan.** The template fits
modules with aggregates, a transaction boundary and endpoints. It does not fit everything:

- `shared` is flat — value types only, no layers to separate
- `platform` groups by concern (`api/error`, `api/jpa`, `api/web`) and then by mechanism
  (`internal/outbox`, `internal/idempotency`), because those are independent mechanisms rather
  than layers of one thing
- a module with real domain events will grow `internal/domain/event/`; `accounting` may want
  `internal/service/posting/` for the posting engine

**Every `api/query` method gets a test.** That surface is what other modules depend on, and HTTP
tests do not touch it — `organization` shipped six untested published methods before
`PublishedApiIT` was written. Seed those tests with raw SQL, so a bug in a service cannot make a
query test pass by agreeing with it.

---

## Conventions

| | |
|---|---|
| Schema | One Postgres schema per module |
| Keys | **UUIDv7.** Entities: `@UuidGenerator(style = Style.VERSION_7)` (Hibernate). Raw SQL: `DEFAULT uuidv7()` (Postgres 18). **Never hand-roll a generator.** |
| Tables | `snake_case`, singular, `*_id` references |
| Enums | `varchar` + `CHECK`. Not Postgres enum types, never ordinals. |
| Timestamps | `timestamptz`, UTC. **`occurred_at` = when it happened in the business; `created_at` = when this system was told.** Never one column for both. |
| Business dates | `timestamptz`, not `date` — two movements on the same afternoon still need a definite order |
| Cross-module FK | None. Plain `uuid` column, no constraint. Within a module, use FKs freely. |
| Errors | **One exception class: `DomainException`.** A new failure is a new `ErrorCode` enum constant, never a new exception type. Codes are `MODULE.CONDITION`, carry a `description()`, and are published to `docs/api/error-catalog.md` (generated). One `@RestControllerAdvice` maps `Problem` → HTTP, and it is the only place below the web layer that knows HTTP exists. |
| Endpoints | `/api/v1`. State transitions are commands (`POST /sales-orders/{id}/confirm`), not `PATCH status`. |
| Tests | Testcontainers + real Postgres. No H2 — it cannot test locking, deferred constraints or revoked grants. |
| Commits | One vertical slice per commit (migration + aggregate + service + controller + test), not one file per commit |

---

## The nine tests that must exist

These substitute for the code review a solo developer does not have. If time runs short they are the last thing to cut, not the first.

1. Boundary violation fails the build — 11 rules, including "`DomainException` is the only throwable" and "HTTP stays in the web layer"
2. Ledger reconciliation — replay `stock_movement`, assert equality with `stock_balance`
3. Trial balance is exactly zero after a full purchase→sale cycle
4. Concurrency — two parallel deliveries for the last unit: one succeeds, one fails, stock never negative
5. Idempotency — replayed key returns stored response, creates nothing
6. Authorization negative — branch A user cannot reach branch B by direct id
7. Immutability — `UPDATE`/`DELETE` on a ledger row fails at the database
8. Posting into a closed fiscal period is rejected
9. End-to-end purchase→sale with stock, AR, AP and trial balance asserted

---

## Do not

- **Add Spring Modulith or any other modularity framework.** The module model is ours: package structure + ArchUnit rules we write. No framework defines what a module is, what a published API is, or which Boot version we may run. ArchUnit is fine — it is a test-scope assertion library, not a framework.
- Add Kafka, gRPC, Redis, or a message broker. Durable events use our own `outbox` table drained by a scheduled poller (spec §11.2).
- Add multi-tenancy machinery. This is single-tenant — no `tenant_id`, no RLS.
- Add a `ValuationMethod` enum. Valuation is moving weighted average. One decision, made.
- Build a workflow engine. Document state machines with configurable-optional steps.
- Write speculative microservice extraction plans.
- Create abstractions before there is a second implementation.
- Expand scope. Deferred: production/BOM, multi-currency, returns, reporting, FEFO, serial numbers, landed cost, bins, cost centres, budgets, financial statements.

---

## How we work together

This is pair programming. The human is the reviewer, and a reviewer who cannot follow what
happened cannot review it. **Plan first, one step at a time, and stop for approval.**

### 1. Plan before code — always

Before any module, and before any slice bigger than a single file, write a plan to
`docs/plans/NN-<name>.md` and **stop for explicit approval**. Do not write production code, tests,
or migrations until the plan is approved.

A plan states:

| Section | Content |
|---|---|
| Goal | One paragraph. What works after this that did not before. |
| In scope / out of scope | Explicit. Out of scope is the more important half. |
| Schema | Tables, columns, types, constraints, indexes. The actual DDL shape. |
| Aggregates | Roots, invariants, which rules live in which method |
| API surface | Endpoints, request/response shapes, error codes |
| Files | Every file to be created or changed, with its path |
| Tests | What is asserted, and which of the nine mandatory tests this touches |
| **How you verify it** | Manual steps — `curl` commands, SQL queries, what to look for. Not "run the tests". |
| Open questions | Anything needing a decision before starting |

### 2. Announce before acting

Say what is about to happen and why, then wait. No silent multi-step runs. If a step uncovers
something that changes the plan, stop and say so rather than adapting on the fly.

### 3. Work in reviewable slices

One slice at a time. After each: what changed, how to verify it by hand, what is next. Then wait.
A slice that cannot be reviewed in one sitting is too big — split it.

### 4. Verification is the human's, not the test suite's

Green tests are necessary, not sufficient. Every slice ships with manual verification steps so the
behaviour can be seen directly. Tests prove it did not break; the human confirms it is right.

### 5. Deviations stop the work

Any departure from the spec — a different mechanism, a changed table shape, a reordered phase —
gets raised **before** it is implemented, and recorded in the `docs/PROGRESS.md` decision log after.

### 6. Never commit unasked — and never sign the commit

Propose the commit and its message, then **stop**. The human runs it, or says "commit it".
"I am committing this" is not asking. Approval for one commit is not approval for the next.

**No Claude attribution in any commit message.** No `Co-Authored-By`, no session trailer, no
mention of Claude or AI anywhere in the subject or body. These commits are published under the
human's name; the message describes the change and the reasoning, and nothing about who wrote it.

---

## Session protocol

1. Read `docs/PROGRESS.md` — it says what phase we are in and what is next.
2. Read the relevant section of the spec before implementing.
3. Check `docs/plans/` for an approved plan covering the work. No approved plan means the next
   action is to write one, not to start coding.
4. Update `docs/PROGRESS.md` when a slice is done. It is the checkpoint; keep it current or it is
   worthless.
