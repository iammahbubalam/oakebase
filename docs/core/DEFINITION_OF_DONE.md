# Definition of done

Run through this before calling a module, or any substantial feature slice, finished. Read it
like a senior engineer doing a pre-production review of someone else's PR — every box either has
evidence (a test, a measurement, a grep) or it isn't checked. "Looks fine" is not evidence.

Not everything here applies to every module. `catalog` is internal master-data CRUD with no
concurrent-write hotspot and no public traffic; a future `sales` endpoint confirming an order
against the last unit of stock is exactly the hotspot this list is written for. Where a section
doesn't apply, say why in the module's `docs/core/plans/NN-*.md`, don't just skip it silently.

This list is itself covered by rule 5 in `CLAUDE.md`: a module that fails a box here is a
deviation, and gets fixed or explicitly deferred with a reason recorded in `docs/core/PROGRESS.md` —
never silently shipped short.

**This is the detailed twin of `docs/core/architecture/03-implementation-guide.md` §7** ("Before you
call a module done"). §7 is the quick-glance list; this is what each line of it actually means and
how to check it. Where the two ever disagree, the guide is authoritative — fix this file, not the
guide.

---

## 0. Prerequisite

- [ ] `docs/core/plans/NN-name.md` exists, approved, its "Open questions" section is empty.
- [ ] Shipped code matches the plan. Every place it doesn't is a recorded deviation, not a silent
      drift — check the plan's own text for a "corrected while implementing" note, and check
      `docs/core/PROGRESS.md`'s decision log has an entry for it.

## 1. Architecture and module structure

**Strictly follow the package shape in guide §1 — verbatim, not "close enough."** The table there
is the whole contract:

| Package | Holds | Never holds |
|---|---|---|
| `api/query` | published read-only interfaces other modules call | any operation that writes |
| `api/command` | published write interfaces + the records they take | anything callable without its own transaction |
| `api/view` | records queries return | logic beyond a static `of(...)` mapper; **never an entity** |
| `api/type` | published vocabulary (enums) | behaviour |
| `api/event` | events other modules consume | anything synchronous |
| `internal/domain` | aggregates **with behaviour**, value objects, stateless policy classes | Spring annotations other than JPA; repositories; HTTP |
| `internal/error` | the module's `ErrorCode` enum — **exactly one file** | a second error enum anywhere else |
| `internal/permission` | one `Permission` enum + one `@Component` `PermissionCatalog` | permission checks themselves |
| `internal/persistence` | Spring Data repository interfaces | business rules; `@Transactional` |
| `internal/guard` | this module's implementations of `platform/api/guard` contracts — read-only answers about its own data (guide §2.6) | writes; `@Transactional`; authorization |
| `internal/security` | this module's implementations of `platform/api/security` contracts | `@Transactional` — delegate to a service instead |
| `internal/service` | application services — **the transaction boundary**, one command/method/transaction | SPI adapters; utilities; policy classes |
| `internal/service/command` | command records — the input side of a service method | view/response shapes |
| `internal/listener` | event handlers, idempotent, keyed on event id | anything enforcing an invariant (rule 2) |
| `internal/job` | scheduled sweeps/pollers | a business rule — jobs orchestrate, services decide |
| `internal/web` | controllers mapping request → command → response | any rule; any `@Transactional` |
| `internal/web/request` | request records, Bean Validation lives here | anything else |
| `internal/web/view` | response records — **only** if the module publishes no `api/view` | — |

- [ ] Every file lives in the package that matches what it *is*, not where it was convenient to
      drop it — a repository in `service/` because it was written alongside one, a value object in
      `web/` because a controller needed it first. Same kind of file, same folder, every time.
- [ ] **One package, one kind of thing.** If you cannot name a package's contents without saying
      "and" (guide §1's own example: a `service/` package once held services, a crypto utility and a
      policy class — nobody noticed until someone read the folder), split it.
- [ ] **A package exists only once its first file does.** No empty `api/event/` in a module that
      publishes no events — that teaches the next reader the structure is decoration, not a rule.
- [ ] Naming says what a thing is, not an implementation detail or a layer label: `requireReadable`,
      not `checkAndThrow404`; `PriceListRepository`, not `PriceListDao` or `PriceListRepo`. A class
      name and its file name match exactly (one public top-level type per file).
- [ ] Any deviation from the table above (`shared` is flat; `platform` groups by mechanism, not
      layer) is a module that is *genuinely* different, and says why in its own plan — not a
      shortcut taken because the table was inconvenient this time.
- [ ] `ModuleBoundaryTest` passes with **no new exceptions** carved into it — if one was added
      (like `catalog`'s `organization.api` import), it's justified in the plan, not just made to
      compile.
- [ ] The module imports another module's `api/` and nothing else — never `internal/`, never a
      table across a module boundary. `grep -rn "\.internal\." core/src/main/java/.../<other-module>`
      run from inside this module: zero hits outside the module's own `internal`.
- [ ] `@Transactional` appears only in `internal/service` — controllers, repositories and
      aggregates carry none. One command = one service method = one transaction (rule 6); grep for
      a service method that calls two other `@Transactional` methods and commits twice by accident.
- [ ] No cross-module foreign key. Cross-module references are a plain `uuid` column, validated
      through the target module's published `api/query`, never assumed.

## 2. Domain-driven design and aggregate quality

- [ ] Rich aggregates, not anemic ones (rule 17): business rules live in aggregate methods
      (`archive()`, `update()`, invariant checks in the constructor/`apply`), not in a service
      reading and writing bare fields. A service should read as orchestration — load, check
      cross-aggregate things, call the aggregate, save — not as the place the rules actually live.
- [ ] Invariants that need another aggregate's data (a category belongs to this organization, a
      parent has no parent of its own) live in the **service**, documented as to why the aggregate
      can't check it itself (it may not hold a repository).
- [ ] Invariants that need only the aggregate's own state live in the **aggregate**, and where a
      bypass would be silent and costly, are backed by a database `CHECK` too (belt and braces —
      see `Product`'s shelf-life rule, `TaxCode`'s rate bound). Neither alone is sufficient: the
      aggregate gives a clean `DomainException`; the constraint catches a bypass (a migration, a
      repair script, a future importer that skips the service).
- [ ] Value objects for anything with its own validation rules used by more than one field (`Code`,
      `Money`, `Quantity`) — not a bare `String`/`BigDecimal` re-validated at every call site.
- [ ] A balance, running total or derived quantity is never a stored field on master data (rule 1)
      — it's computed from the ledger, or it's a genuinely separate derived row with its own
      `@Version` and a reconciliation path back to the source (see spec §8.2 for the shape this
      takes once `inventory` exists).
- [ ] Aggregate roots are the only things loaded and saved directly; anything owned by one (a line
      item, a conversion row) is reached through the root or is its own root with an explicit
      reason (like `UomConversion` — create/delete only, no lifecycle of its own).

## 3. Code quality

- [ ] No duplicated logic across two files that should share one method — same rule expressed
      twice by two authors (or two passes) drifts the moment one gets a bug fix and the other
      doesn't. `grep` for the same validation string or arithmetic in more than one place.
- [ ] Single responsibility genuinely, not just by class name: a service method does one thing at
      one level of abstraction. If a method's steps are "check A, check B, check C, then do the
      actual work," that's fine; if it's "check A, and also parse this JSON, and also compute this
      unrelated report," it's doing two jobs.
- [ ] No dead code: unused private methods, unused repository query methods, unused imports.
      `grep -rn "methodName" core/src/` for anything suspicious before deleting; three of these were
      found and removed in the `catalog` audit (`Objects_equals`, two unused `existsBy...` queries).
- [ ] Naming says what a thing is, not how it's implemented (`requireReadable`, not
      `checkPermissionAndThrow404IfFails`). A reader should not need the method body to know what
      calling it does.
- [ ] Comments explain **why**, never **what** — a comment restating the line below it is noise; a
      comment explaining a non-obvious invariant, a prior incident, or a deliberate trade-off earns
      its place. `@Transactional` and its javadoc are in the right order (the annotation does not
      orphan the comment above it — a real defect found and fixed in this codebase).
- [ ] No magic numbers/strings for anything with meaning elsewhere in the system — a scale, a
      status string, a permission code — pulled from the shared constant/enum, not retyped.
- [ ] Records for every DTO (rule 11) — no hand-written getter/setter/equals/hashCode class doing a
      record's job.
- [ ] Nothing here would make a reviewer ask "why does this exist" or "what happens if X" without
      the code itself answering — if you can't answer that question standing here, a future reader
      can't either.

## 4. Correctness and concurrency — the two-buyers-one-unit question

For every endpoint that reads a value and later writes based on it — a stock check before a
reservation, a "does a price exist" check before an insert, an authorization decision before a
mutation — ask concretely: **what happens if a second, identical request arrives between the read
and the write?** Then answer it with a mechanism, not a hope.

- [ ] Every mutable aggregate root carries `@Version` (rule 7). A losing concurrent writer gets
      `OptimisticLockingFailureException` → `412`, not a silently discarded update.
- [ ] `If-Match`/`ETag` version comparisons happen **inside the writing transaction**, not in an
      earlier read-only one — a comparison made in a prior transaction cannot see a change
      committed between the read and the write (this exact bug existed and was fixed here; see
      `ETag`'s own javadoc for the story).
- [ ] For a genuine "first write wins, and the loser must know it lost" race — two callers setting
      a price for the same product for the first time, two callers confirming the last unit of
      stock — a plain read-check-write is not enough, because two callers can both pass the read
      check before either writes. The fix is a database-enforced decision: a unique constraint plus
      `INSERT ... ON CONFLICT DO NOTHING` (used for `price_list`'s upsert here), or row-level
      locking (`SELECT ... FOR UPDATE`, for `inventory`'s stock balance once it exists), never a
      Java-level `if (!exists)` on its own.
- [ ] **Concretely, for the "two people buy the last unit" case**: the stock check and the
      reservation/decrement happen in the same transaction, against a row lock or a
      version-checked update — `UPDATE stock_balance SET on_hand = on_hand - ? WHERE ... AND
      on_hand >= ?` succeeding or affecting zero rows, not a `SELECT` followed by a separate
      `UPDATE`. One caller gets the unit; the other gets a clean domain error (`409` insufficient
      stock), on-hand never goes negative. This is test 4 of the nine, and it must be a real test
      with two threads/connections, not reasoned about — a race that "should be fine" is exactly
      the class of bug that ships green.
- [ ] Every event handler is idempotent (rule 14) — delivery is at-least-once, so a handler that
      isn't safe to run twice on the same event will eventually run twice.
- [ ] `Idempotency-Key` handling exists wherever this module has a state-changing endpoint whose
      duplicate execution would be more than a duplicate-key `409` (rule 13) — see
      `docs/core/PROGRESS.md`'s Phase 3 note on why this is deferred safely for `catalog` and not for
      anything that posts to a ledger.
- [ ] No lost-update window between a permission check and the write it guards — the check and the
      mutation are in the same transaction, not "check via one call, mutate via a later one" with a
      gap a second request can land in.

## 5. Performance

- [ ] **No N+1 queries.** Measured, not eyeballed: Hibernate `Statistics.getPrepareStatementCount()`
      around a list endpoint, asserting a constant count independent of row count (1 product costs
      the same query count as 10). Every list-returning method in this module has been checked this
      way at least once.
- [ ] Every column a query filters or sorts on has an index, and every index earns its place — no
      single-column index that's a strict prefix of an existing composite unique constraint on the
      same table (four of these were found and dropped from `catalog`'s migration).
- [ ] Every list endpoint that can return an unbounded number of rows has a pagination story —
      either genuinely bounded by the domain (a product's variants, a product's conversions — small
      by construction) or paginated (cursor, not offset, for anything ledger-shaped or otherwise
      unbounded — spec §13.1).
- [ ] No `SELECT *`-shaped over-fetch: projections/`@Query` for a single column a hot path needs
      (`findOrganizationIdById`, not loading the whole aggregate to read one field), the same
      pattern `LocationRepository`/`ProductRepository` already use.
- [ ] No blocking call inside a loop that could be a single batched query or a single `IN (...)`.
- [ ] Nothing in this module runs a full-table scan on a table that will grow — checked against the
      migration's own index list, not assumed safe because it works on an empty dev database.

## 6. Reliability, fault tolerance, resilience

- [ ] Every external dependency call (a call to another module's `api/`, a JDBC call, anything over
      the network once one exists) has a defined failure behavior — what the caller sees, and
      whether it's safe to retry. "Throws whatever the driver throws" is not a defined behavior.
- [ ] A failure to write a side effect (audit, a future outbox event) never fails the operation it
      is describing — see `AuditLogWriter`'s own reasoning: losing the record is bad, refusing the
      business operation because the record couldn't be written is worse.
- [ ] No unbounded retry, and no retry at all around a non-idempotent operation without the
      idempotency mechanism above already in place.
- [ ] The system degrades in a stated way under partial failure, not an unstated one — if a
      dependency is unavailable, does this endpoint 5xx immediately (fine, if that's the decision)
      or hang until a client timeout (never fine)? Every blocking call has a timeout with a value
      someone chose on purpose.
- [ ] No single point of failure introduced casually — a synchronous call into another module inside
      a transaction is fine (that's the architecture, rule 2), but a call to something outside the
      transaction boundary that the whole request now depends on is a decision, not an accident.
- [ ] Startup fails loudly on missing required configuration (a signing key, a required env var) —
      never a silently-wrong default (rule 15's spirit extended to every "must be configured"
      value, not only secrets).

## 7. Security

- [ ] Permission **and** scope checked at the application service, never only in the controller
      (rule 12) — a scheduled job or an event handler calling the same service gets the same check.
- [ ] Out-of-scope entities return 404 with the identical error code a nonexistent id would return
      (rule 16) — proven by a test that compares the two response bodies, not just their status
      codes (a matching status with a differing code is still an oracle).
- [ ] Every endpoint that creates something new checks authorization **before** any existence check
      that could leak information to an unauthorized caller.
- [ ] Input validated at the boundary (Bean Validation on the request record) **and** re-validated
      in the aggregate — the aggregate does not trust that the boundary caught everything, because
      the aggregate is reachable from other callers (a future importer, a repair script) that skip
      the boundary.
- [ ] No secret, token, password hash or device id in a log line, an audit entry, or an error
      message sent to a client (rule 15's spirit; `AuditLog`'s own javadoc states this explicitly).
- [ ] `include-message: never` / `include-stacktrace: never` respected — no exception message that
      could carry a table name, a SQL fragment, or another user's data is ever echoed to the client
      (`IllegalArgumentException`/`NullPointerException`/`DataIntegrityViolationException` are all
      deliberately suppressed for this reason in `GlobalExceptionHandler` — a new handler added for
      a new exception type follows the same rule).
- [ ] Rate limiting exists wherever a caller could cheaply cost the server expensive work or brute
      force a guess — authentication endpoints, unauthenticated endpoints, anything that hashes a
      password or issues a token. **Not** blanket-required on every authenticated internal CRUD
      endpoint in a single-tenant, staff-only ERP — decide per endpoint whether the exposure exists,
      state the decision, don't cargo-cult it everywhere or skip it everywhere.
- [ ] SQL injection impossible by construction — parameterized queries only; sorting/filtering
      through an explicit allow-list of fields, never string-built into JPQL or native SQL.

## 8. Observability

- [ ] Every request-scoped log line carries the correlation id (via MDC/`CorrelationIdFilter`), so
      one request's log lines can be found together.
- [ ] Expected outcomes (a duplicate code, a validation failure) log at `DEBUG`; a caller-side
      mistake the server should still know about logs at `WARN`; a genuine defect (a null
      dereference, an unmapped exception) logs at `ERROR` with full detail server-side and nothing
      but a correlation id to the client. Log level says who's at fault, not how loud the developer
      felt.
- [ ] A security-relevant event (permission denied, login failure, a token reuse/theft signal) is
      written to `AuditLog`, in its own transaction, so it survives the rejection it's describing —
      not skipped because the check that denies it lives outside the normal
      `AuthorizationService.require` path (a real gap found and fixed for `catalog`'s global-read
      exception).
- [ ] Nothing logs at a volume that turns a legitimate retry storm or a scan into a log-flood
      amplifier — checked specifically for any endpoint reachable before authentication.
- [ ] Metrics/traces exist for the operations worth seeing when something goes wrong — not
      necessarily every method, but at minimum every write path a business decision depends on.

## 9. API and production readiness

- [ ] State transitions are commands (`POST /thing/{id}/archive`), never a `PATCH` setting a status
      field — a transition has rules; a field assignment does not enforce them.
- [ ] Every response is a DTO record; no entity, no lazy-loading proxy, ever serialized to a client
      (rule 11).
- [ ] Every documented error code in the plan is actually reachable and actually tested — not just
      declared in the enum.
- [ ] `docs/core/api/error-catalog.md` and `docs/core/api/permission-catalog.md` regenerated and checked in —
      zero drift between what the code declares and what's committed.
- [ ] Every migration has been run against real Postgres via Testcontainers (not just "it compiles
      to valid SQL") — `ddl-auto: validate` catches an entity/schema mismatch, and only running it
      proves the catch happened.
- [ ] Nothing here breaks the previous phase's tests — the full suite (`./mvnw verify`), not just
      this module's own tests, is green.

## 10. Testing

- [ ] Every `api/query` and `api/command` method has a test seeded with raw SQL — not through the
      service under test, which can agree with its own bug (this is already a CLAUDE.md rule;
      repeated here because it's the first thing skipped under time pressure).
- [ ] The full HTTP vertical slice is tested: create, read, list, update, lifecycle transitions,
      every uniqueness rule (including the "same code in two different scopes is allowed, same code
      twice in one scope is refused" pair — both directions, not just the refusal).
- [ ] An isolation test in the shape of test 6 exists for this module if it has any scoped data —
      an out-of-scope caller gets 404 by direct id, and that response is byte-for-byte identical in
      shape to a nonexistent id's response.
- [ ] `module-auditor` has been run and every finding triaged: fixed with a test that would have
      caught it, or explicitly rejected with a stated reason — never silently ignored.
- [ ] At least one test per aggregate invariant is a **mutation test** in spirit: delete or invert
      the check, confirm the test goes red, put it back. A test that would pass even with the rule
      removed is not proving what it claims to.

## 11. Documentation and process

- [ ] `docs/core/PROGRESS.md` updated: phase checklist ticked, a decision-log entry for every real
      design call (not every trivial one — the ones a future reader would ask "why was it done this
      way" about).
- [ ] Every known, deliberately-deferred gap is written down where the next person will see it
      before they need it (see the Phase 3 idempotency note) — never left as something only this
      session's memory holds.
- [ ] No `TODO`/`FIXME`/`XXX` left in the module. A real follow-up item goes in
      `docs/core/PROGRESS.md`'s roadmap, not a comment nobody greps for.
- [ ] Nothing was committed without being asked, and no commit carries AI attribution — this is
      process, not code, but it's still part of "done" (rule 6).
