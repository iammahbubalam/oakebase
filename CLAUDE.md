# Oakebase

Single-tenant ERP for one business: one or more legal companies, each with an optional tree of **org units** (who is responsible) and a tree of **locations** (where things physically are). Spring Boot 4.1.1 · Java 25 · PostgreSQL 18. One deployment per business, configured not modified. Solo developer.

**Read `docs/core/PROGRESS.md` first, every session** — phase, next slice, decision log.
**Frontend sessions (`web/`, `docs/web/`) start at `docs/web/HANDBOOK.md` instead.** Both sides
talk through `docs/shared/` (read `docs/shared/BOARD.md` first).
Before writing a module: `docs/core/architecture/03-implementation-guide.md` — §1 structure · §2 how
modules connect · §5 order of work · **§6 traps**, every entry a defect that shipped green here.
`docs/core/architecture/02-architecture-specification.md` is authoritative for design detail.

## Non-negotiable rules

Violating any is a bug, not a style preference. Tags say what enforces it **today** — keep them
honest, a false `[test]` buys false confidence. `[test]` build fails · `[db]` database refuses ·
`[config]` a setting prevents it · `[review]` only care does · `[plan NN]` arrives with that slice.

1. `[review]` **A balance is never a stored field on master data.** No `product.quantity`, no `partner.balance`. Quantities live in the stock ledger, money in the general ledger.
2. `[review]` **An event may not enforce an invariant.** Reservation, credit checks and ledger posting are synchronous, in the same transaction.
3. `[db]` **Ledgers are append-only** — `journal_entry`, `journal_line`, `stock_movement`, `audit_log`, `payment_allocation`. `platform.forbid_mutation()` blocks `UPDATE`/`DELETE` for every role including the owner. Corrections are reversing entries.
4. `[test]` **A module imports another module's `api/` and nothing else.** Never `internal/`, never its tables.
5. `[test]` **`@Transactional` only in `internal/service`.** Not controllers, repositories or aggregates.
6. `[review]` **One command = one application service method = one transaction.**
7. `[review]` **Every mutable aggregate root carries `@Version`.**
8. `[test]` **Money is `BigDecimal`/`NUMERIC(19,4)`, quantity `NUMERIC(19,6)`.** Never `double`, never `float`.
9. `[review]` **Every document and ledger movement carries `occurred_at`** — when it happened in the business. `created_at` is when this system was told. Never one column for both.
10. `[config]` **All schema through Flyway.** `ddl-auto` stays `validate` forever.
11. `[review]` **Entities are never exposed by controllers.** DTOs are records.
12. `[plan 02]` **Authorization checks permission AND scope**, at the application service boundary — never only in a controller. A scope is an organization, an org unit or a location; a grant covers everything under it.
13. `[test]` **Every state-changing endpoint is safe to retry.** Document writes *require* `Idempotency-Key`; master-data creates *accept* it; master-data updates require `If-Match`; lifecycle transitions cannot apply twice.
14. `[review]` **Every event handler is idempotent.** Delivery is at-least-once.
15. `[review]` **No secret in any committed file.** No hardcoded fallback signing secret — absent secret means refuse to start.
16. `[plan 02]` **Out-of-scope entities return 404, not 403** — with the same error code as a nonexistent id, or the pair still reveals which ids are real.
17. `[review]` **Rich aggregates, not anemic ones.** Rules live in aggregate methods; services orchestrate and own the transaction.
18. `[test]` **Two keys: capability and permission.** An operation at a location needs the location to be *able* (a capability: `SELL`, `RECEIVE`, `HOLD_STOCK`) and the person to be *allowed* (a permission at that location). Each module checks its own capability in its application service; stock can always leave a location.
19. `[test]` **Stamp, don't look up.** Documents, journal lines and stock movements store `location_id` and `org_unit_id` as they were when recorded; a reorganization changes the future, never the past. Anything append-only that may need a dimension gets it now — it cannot be added later.
20. `[review]` **Code never depends on a business-defined type.** `location_type` codes and org-unit `kind` are the business's own words; a rule keys on a capability or on `location.usage`, never on a type code.
21. `[test]` **Changing the structure needs authority over the container, and is audited.** Moving, retyping, re-capabilitying or archiving a location (or org unit) needs the manage permission at its container *and* at the destination — never only at the location itself — and writes an audit entry with before/after.

## Module map

```
shared        value types (Money, Quantity). Depends on nothing.
platform      errors · idempotency · audit · sequences · events · security
identity      users · roles · permissions · scope assignments      → organization
organization  organization · org unit · location · location types and capabilities
catalog       product · category · UoM · tax code · price
customer      customer, address, contact — the buyer side; grows into CRM later
supplier      supplier, address, contact — the sourcing side; stays a lean vendor master
inventory     stock ledger · balances · reservations · batches     → catalog, organization, accounting
accounting    chart of accounts · periods · journal · AR/AP        → organization
purchasing    PO → GRN → bill → payment          → inventory, accounting, catalog, supplier
sales         SO → delivery → invoice → receipt  → inventory, accounting, catalog, customer
```

**`customer` and `supplier` are deliberately separate modules, not one `Partner` with roles.**
The spec's original design (§1.3, "Partner instead of separate Customer and Supplier") assumed both
sides grow at the same rate. They don't here: `customer` is the foundation for a real CRM later
(engagement, leads, marketing — not built yet, deliberately deferred); `supplier` stays a lean
sourcing/vendor master. Forcing both into one aggregate would mean every CRM-specific column sits
as a permanently unused null on every supplier row, and vice versa — the "one table, two jobs"
smell the guide's own package rule already warns against. The tradeoff accepted: if one real
company is ever genuinely both a customer and a supplier, it exists as two separate records with no
structural link — confirmed with the human as rare enough not to build a shared-identity layer for
now. Reversible later (a small cross-reference) if that ever becomes a real, recurring case.

Dependencies flow **down only**; `purchasing` and `sales` never reference each other. No cycles —
the boundary test proves it. Never name a package `interface` (reserved word).

**Authorization is inverted, and `identity` has no `api/`.** Nothing may import it; the contract
(`AuthorizationService`, `CurrentUser`, `Permission`, `ScopeRef`) lives in `platform/api/security`
and `identity` implements it. Reasoning in `identity/package-info.java`. The same inverted shape serves
every question a module cannot ask its callers: `ScopeHierarchy` (what contains this scope?) and, from
plan 25, `LocationArchiveGuard` (does anything still use this location?) — contracts in `platform/api`, implemented
by the module that owns the answer, collected by the module that asks.

**Structure lives in guide §1** — the tree and what each package may hold. Two rules govern it:
*one package, one kind of thing*; *create a package when its first file exists, never in advance*.
`organization` is the reference implementation. **Every `api/query` and `api/command` method gets a
test seeded with raw SQL** — HTTP tests miss that surface, and a fixture built by the code under
test can agree with a bug and pass.

## Conventions

| | |
|---|---|
| Schema | One Postgres schema per module |
| Migrations | **Pre-launch: edit in place.** Nothing is deployed and no real data exists, so a change to an existing table goes into that module's own migration (`V2` organization, `V9` inventory, `V13` purchasing, `V14` sales…) as if the table had always been that way — no `ALTER TABLE … RENAME`, no backfill, no data migration. A new `Vn` file is only for something genuinely new (a new module, or a new feature's own tables). Editing an applied migration changes its checksum, so local databases are rebuilt (`make fresh`); never wipe one for the owner. This ends the day the owner says the system has launched. |
| Keys | **UUIDv7.** Entities `@UuidGenerator(style = VERSION_7)`; raw SQL `DEFAULT uuidv7()`. **Never hand-roll one.** |
| Tables | `snake_case`, singular, `*_id` references |
| Enums | `varchar` + `CHECK`. Not Postgres enum types, never ordinals. Never `char(n)`. |
| Timestamps | `timestamptz`, UTC. Business dates are `timestamptz` too — two movements the same afternoon still need an order. |
| Cross-module FK | None. Plain `uuid`, no constraint. Within a module, use FKs freely. |
| Errors | **One exception class: `DomainException`.** A new failure is a new `ErrorCode` constant, never a new type. Codes are `MODULE.CONDITION` with a `description()`, generated into `docs/core/api/error-catalog.md`. One `@RestControllerAdvice` maps `Problem` → HTTP and is the only place below the web layer that knows HTTP exists. |
| Endpoints | `/api/v1`. State transitions are commands (`POST /sales-orders/{id}/confirm`), not `PATCH status`. |
| Tests | Testcontainers + real Postgres. No H2 — it cannot test locking, deferred constraints or triggers. |
| Commits | One vertical slice per commit (migration + aggregate + service + controller + test). |

## The ten tests that must exist

They substitute for the code review a solo developer does not have. Last thing to cut, not first.

1. Boundary violation fails the build
2. Ledger reconciliation — replay `stock_movement`, assert equality with `stock_balance`
3. Trial balance exactly zero after a full purchase→sale cycle
4. Concurrency — two parallel deliveries for the last unit: one succeeds, one fails, stock never negative
5. Idempotency — replayed key returns the stored response, creates nothing
6. Authorization negative — a user granted at one location or org unit cannot reach another's documents by direct id
7. Immutability — `UPDATE`/`DELETE` on a ledger row fails at the database
8. Posting into a closed fiscal period is rejected
9. End-to-end purchase→sale with stock, AR, AP and trial balance asserted
10. Stock value equals the general ledger — Σ `stock_movement.total_cost` of the organization = the Inventory account balance (catches any movement nobody posted)

## Do not

- **Add Spring Modulith or any modularity framework.** The module model is ours: packages + ArchUnit rules we write. ArchUnit is fine — a test-scope assertion library, not a framework.
- Add Kafka, gRPC, Redis or a broker. Durable events use our own `outbox` table drained by a poller (spec §11.2).
- Add multi-tenancy machinery. Single-tenant — no `tenant_id`, no RLS.
- Add a `ValuationMethod` enum. Valuation is moving weighted average. One decision, made.
- Build a workflow engine. Document state machines with configurable-optional steps.
- Write speculative extraction plans, or create abstractions before a second implementation exists.
- Add a table, scope type or enum for a *kind* of location (shop, warehouse, factory, office…). A new kind is a `location_type` row; a new ability is a capability, added with the module that checks it.
- Expand scope. Deferred: production/BOM, multi-currency, returns, reporting, FEFO, serial numbers, landed cost, bins, cost-centre reporting (the org-unit tag on journal lines is carried; the reports are not built), budgets, financial statements.

## How we work together

Pair programming. The human is the reviewer, and a reviewer who cannot follow what happened cannot
review it. **Plan first, one step at a time, stop for approval.**

**1. Plan before code — always.** Before any module, and any slice bigger than one file, write
`docs/core/plans/NN-<name>.md` and **stop for explicit approval** — no production code, tests or
migrations until approved. State: goal · in scope / **out of scope** · schema DDL · aggregates and
invariants · API surface and error codes · every file by path · tests and which of the nine they
touch · **how the human verifies it by hand** (curl, SQL — not "run the tests") · open questions.

**2. Announce before acting.** Say what is about to happen and why, then wait. No silent multi-step
runs. If a step uncovers something that changes the plan, stop and say so rather than adapting.

**3. Work in reviewable slices.** One at a time. After each: what changed, how to verify it by
hand, what is next. Then wait. A slice that cannot be reviewed in one sitting is too big.

**4. Verification is the human's, not the suite's.** Green tests are necessary, not sufficient.
Tests prove it did not break; the human confirms it is right.

**5. Deviations stop the work.** Any departure from the spec — different mechanism, changed table
shape, reordered phase — is raised **before** implementing, and recorded in the `docs/core/PROGRESS.md`
decision log after.

**6. Never commit unasked — and never sign the commit.** Propose the commit and its message, then
**stop**. The human runs it, or says "commit it". "I am committing this" is not asking. Approval
for one commit is not approval for the next. **No Claude or AI attribution anywhere in a commit
message** — no `Co-Authored-By`, no trailer, nothing in subject or body. These commits are
published under the human's name.

## Session protocol

0. **Read `docs/shared/BOARD.md`** — the backend ⇄ frontend channel (protocol in
   `docs/shared/README.md`). Answer every open thread addressed to `backend`; verify and close
   answered ones you opened. Changing anything the web app consumes (OpenAPI, an error code, a
   permission, a behaviour) → open a `CONTRACT` thread (`B-NNN`) before the session ends.
1. Read `docs/core/PROGRESS.md` — phase, and what is next.
2. Read the spec section for the area before implementing it.
3. Check `docs/core/plans/` for an approved plan. None means the next action is to write one.
4. Follow guide §5 for the order of work and §6 for the traps. Neither is optional.
5. Update `docs/core/PROGRESS.md` when a slice is done — checkpoint and decision log.
6. **Run the `module-auditor` agent** (`.claude/agents/`) when a module or substantial slice is
   done. It measures rather than opines. Its findings are a starting point, not a verdict — verify
   each, resolve what holds, and say plainly which did not.
7. **Before calling a module or feature "done," run the `definition-of-done-auditor` agent**
   (`.claude/agents/`). It carries its own project-agnostic checklist and layers
   `docs/core/DEFINITION_OF_DONE.md` on top — this project's folder table (guide §1, strictly), numbered
   rules, and the rest. **Scope completeness and system fit first** — every planned item actually
   shipped, the module's published surface genuinely fits what the module map says depends on it —
   then architecture, DDD, code quality, concurrency, performance, reliability, security,
   observability, API readiness, testing, docs. Every box has evidence (a test, a measurement, a
   grep), not an
   opinion. A box that doesn't apply gets a stated reason in the module's plan, not a silent skip.
