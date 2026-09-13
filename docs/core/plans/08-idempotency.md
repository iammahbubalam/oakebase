# Plan 08 — idempotency guard

Status: implemented · 2026-09-09 · see `docs/core/PROGRESS.md`'s decision log for the audit pass and
what it found

## Why, and what's already decided

Phase 3's own checklist (`docs/core/PROGRESS.md`) puts this first, explicitly, ahead of any ledger work:
*"Idempotency store + interceptor (rule 13), platform-level, before any endpoint in this phase
ships."* Rule 13 (`CLAUDE.md`) and spec §13.2 have called for this since Phase 0; it was never
built — checked 2026-09-06, the only mention of `Idempotency-Key` anywhere in the codebase is
`SecurityConfig`'s CORS allow-list, which lets the header through and does nothing with it. That
gap is harmless for every module shipped so far, because each one already has an incidental
safety net: a retried `POST /suppliers` hits the `code` unique constraint and gets a clean 409. It
stops being harmless the moment a command posts to a ledger — a retried stock movement or journal
entry has no constraint to catch it, and rules 1-3 already mean a duplicate can only be undone with
a correcting entry, never a delete. Building it now, before the first ledger command exists to need
it, is the point of the checklist's ordering.

**The schema already exists, unused, since Phase 0** — `V1__baseline.sql` declares
`platform.idempotency_key` (`endpoint`, `key_value`, `request_hash`, `response_status`,
`response_body`, `created_at`, `completed_at`) with `UNIQUE (endpoint, key_value)`. **No migration
in this plan.** The job here is the application-layer mechanism that uses it.

**Three design forks, inferred rather than asked about, because each is correctable in review and
none changes the plan's shape if wrong:**

1. **Claim, then complete — a two-phase row, using the schema's own `completed_at` column —
   not a simple check-then-insert.** A simple "does this key exist? if not, run and insert" has the
   identical race `PriceListService.set` already found and fixed for the first-price-upsert case:
   two callers retrying the same request at the same instant both see nothing, both run the
   operation, and one duplicate slips through. The fix is the same pattern that method already
   uses — `INSERT ... ON CONFLICT (endpoint, key_value) DO NOTHING` claims the row atomically; a
   return of zero rows means someone else got there first, and the loser reads that row back to
   decide: `completed_at` set means replay (or conflict, if the payload differs); still `NULL`
   means a genuine concurrent duplicate mid-flight, answered with the same conflict code rather than
   a silent second execution.
2. **The guard runs inside the caller's own transaction — the opposite of `AuditLog`'s
   `REQUIRES_NEW`, and deliberately so.** `AuditLogWriter` escapes the caller's transaction because
   an audit entry must survive the very rollback it is often reporting. Idempotency needs the exact
   opposite property: the claim row, the business write, and the completion update must commit or
   roll back **together**, or a request that fails midway would either double-execute on retry (if
   the claim survived a rollback) or permanently block a legitimate retry (if it did not clean up).
   So `IdempotencyGuardImpl` is a plain `@Component` doing ordinary `JdbcTemplate` calls with no
   transaction annotation of its own — Spring's transaction synchronization is thread-bound, not
   annotation-bound, so as long as it is only ever called from inside an already-`@Transactional`
   application service method, its writes simply join that transaction. No `@Transactional` is
   added to the guard itself, which would violate rule 5 anyway (only `internal/service` carries it)
   — and does not need to, since joining an ambient transaction requires no annotation at all.
3. **`response_status` is stored and replayed as an opaque `int`, chosen by the caller — the guard
   never imports `org.springframework.http`.** The column is HTTP-shaped because spec §7.6 wrote it
   that way, but the value that fills it does not have to come from an HTTP type: the application
   service already knows whether its own operation means 200 or 201, and hands that number to the
   guard the same way `ETag.of(long version)` already treats a version as a plain `long` with no
   HTTP dependency of its own. `IdempotencyGuard`/`IdempotencyGuardImpl` therefore stay entirely
   free of `org.springframework.http`/`jakarta.servlet`, satisfying `ModuleBoundaryTest`'s
   `httpStaysInTheWebLayer` rule by construction, not by care.

## In scope

- `platform.api.idempotency.IdempotencyGuard` — the published contract: one method wrapping "claim
  this key, run the operation at most once, store and replay its result."
- `platform.api.idempotency.IdempotentResult<T>` — `body`, `status`, `replayed`. The `replayed` flag
  exists so a future controller can, if it ever wants to, tell a client "this was a replay" (e.g. a
  header) without the guard needing to know HTTP either way.
- `platform.internal.idempotency.IdempotencyGuardImpl` — the JDBC implementation, raw SQL against
  the existing table (same reasoning as `AuditLogWriter`: append-mostly, nothing for Hibernate's
  identity map to do, and a JPA entity would imply the row can be freely reloaded and edited, which
  is not the shape a claim row has).
- `platform.api.web.IdempotencyKey` — a header-parsing helper matching `ETag`'s shape exactly:
  `require(String header)` throws `COMMON.IDEMPOTENCY_KEY_REQUIRED` (428) if blank, otherwise
  returns the trimmed value. Used by a controller the same way `ETag.require(ifMatch)` already is.
- Two new `CommonError` codes: `IDEMPOTENCY_KEY_REQUIRED` (428) and `IDEMPOTENCY_KEY_CONFLICT`
  (409) — covering both "same key, different request" and "same key, still in flight."
- `IdempotencyGuardIT` — a direct component test, same shape as the existing `AuditLogIT`: no
  controller involved, the guard is exercised through its own interface.

## Out of scope

- **Wiring this into any real HTTP endpoint.** Nothing in this codebase issues a mutating command
  yet that needs it more than its existing unique-constraint safety net already covers. The first
  real consumer is Phase 3's first inventory command, in the next slice — proving the mechanism
  through a live `curl` walkthrough arrives there, not here.
- **Retrofitting rule 13 onto `identity`/`organization`/`catalog`/`supplier`/`customer`'s existing
  endpoints.** A real gap (rule 13 says *every* state-changing endpoint), but a separate, larger
  piece of work than "build the mechanism" — `docs/core/BACKLOG.md` already tracks one instance of it
  (`/auth/refresh`) as depending on this plan; broadening that backlog entry to cover the other
  modules is a documentation update after this ships, not new code now.
- **An expiry/cleanup sweep for old rows.** The table grows without bound as written. Acceptable at
  this business's volume for the foreseeable future — genuinely revisit if it ever becomes a real
  problem, not speculatively now (the same restraint `catalog`'s pricing-tier decision already used).
- Idempotency-Key scoped to a particular caller/account. Spec §7.6 and the existing schema key on
  `(endpoint, key_value)` alone, matching the literal spec; adding an account dimension would be
  new scope nobody has asked for.

## Mechanism

```java
public interface IdempotencyGuard {

    /**
     * @param endpoint       a stable identifier for the operation, e.g. {@code "supplier.create"}
     *                       — a command name, not an HTTP route; never parsed, only compared.
     * @param idempotencyKey the caller-supplied {@code Idempotency-Key} header value
     * @param requestPayload hashed (not stored) to detect the same key reused with a different
     *                       request — canonical JSON via the shared {@code ObjectMapper}, so
     *                       insignificant formatting differences in what a client sent never
     *                       produce a false conflict
     * @param successStatus  the status this operation reports on success, stored and replayed
     *                       verbatim; a plain {@code int} so this interface never depends on HTTP
     * @param responseType   how a replayed response is deserialised back into {@code T}
     * @param operation      runs at most once, ever, per {@code (endpoint, idempotencyKey)} pair
     */
    <T> IdempotentResult<T> execute(String endpoint, String idempotencyKey, Object requestPayload,
                                    int successStatus, Class<T> responseType,
                                    java.util.function.Supplier<T> operation);
}

public record IdempotentResult<T>(T body, int status, boolean replayed) {}
```

Called from inside an already-`@Transactional` application service method — the shape a future
Phase 3 command follows:

```java
@Transactional
public StockMovementView postMovement(String idempotencyKey, PostMovementCommand command) {
    return idempotency.execute("inventory.postMovement", idempotencyKey, command, 201,
            StockMovementView.class, () -> {
                // the actual movement logic — unchanged either way
            }).body();
}
```

`IdempotencyGuardImpl.execute`, in order, all inside the caller's transaction:

1. `INSERT INTO platform.idempotency_key (endpoint, key_value, request_hash) VALUES (?, ?, ?)
   ON CONFLICT (endpoint, key_value) DO NOTHING` — the same atomic-claim pattern
   `PriceListRepository.insertIfAbsent` already uses for an analogous race.
2. **Claimed (1 row inserted):** run `operation.get()`. On success, `UPDATE ... SET
   response_status = ?, response_body = ?::jsonb, completed_at = now() WHERE id = ?` in the same
   transaction, then return `new IdempotentResult<>(result, successStatus, false)`. On an exception
   from `operation`, let it propagate — the transaction rolls back, taking the claim row with it, so
   a genuine retry after a real failure is not permanently blocked.
3. **Not claimed (0 rows inserted):** `SELECT request_hash, response_status, response_body,
   completed_at FROM platform.idempotency_key WHERE endpoint = ? AND key_value = ?`.
   - `completed_at IS NULL` → `IDEMPOTENCY_KEY_CONFLICT` ("still processing; retry shortly").
   - `request_hash` does not match → `IDEMPOTENCY_KEY_CONFLICT` ("same key, different request").
   - Otherwise → deserialise `response_body` as `T`, return
     `new IdempotentResult<>(body, response_status, true)` — **this is test 5.**

## Error codes

`CommonError` (shared, not module-specific — the same reasoning `VERSION_CONFLICT`/
`PRECONDITION_REQUIRED` already use for `ETag`):

- `IDEMPOTENCY_KEY_REQUIRED` — `Problem.PRECONDITION_REQUIRED` (428). Thrown by
  `IdempotencyKey.require`, at the controller, before any transaction opens.
- `IDEMPOTENCY_KEY_CONFLICT` — `Problem.CONFLICT` (409). Covers both sub-cases named above; the
  message text (not the code) distinguishes them, the same way `PRODUCT_PARENT_NOT_FOUND` folds two
  causes into one code for rule 16's reasons — here the reason is simpler: a client cannot act
  differently on the two sub-cases anyway (both mean "send a new key or wait and retry").

## Tests, and which of the nine they touch

All in `IdempotencyGuardIT`, a direct component test — no controller, same shape as `AuditLogIT`:

- **Test 5.** Same key, same payload, replayed: the operation's `Supplier` runs exactly once
  (proven by a counter captured in the test, not just by the returned value matching) and the
  second call returns `replayed=true` with the identical stored body and status.
- A fresh key runs the operation and returns `replayed=false`.
- Same key, different payload: refused with `IDEMPOTENCY_KEY_CONFLICT`; the operation does not run
  a second time.
- **Test 4-shaped concurrency proof:** two threads call `execute` with the identical key
  simultaneously (`CountDownLatch`-synchronised start, the same pattern the mega-audit's price-race
  test already used in this codebase). Exactly one runs the operation; the other either replays
  cleanly (if it observes `completed_at` already set) or receives `IDEMPOTENCY_KEY_CONFLICT` (if it
  observes the claim still in flight) — never a second execution, proven by asserting the counter
  never exceeds one regardless of which branch the second thread takes.
- A failing operation leaves no completed row behind: after `operation` throws, a fresh call with
  the same key runs the operation again rather than replaying a stale failure — proven by deleting
  nothing and instead asserting the second call's counter increments (the rollback already removed
  the claim row, so this is really testing that rollback, not manual cleanup).
- `IdempotencyKey.require` — blank/absent throws `IDEMPOTENCY_KEY_REQUIRED`; a real value passes
  through unchanged (mirrors the existing `ETag` test shape).

## How the human verifies it by hand

This slice ships no new HTTP surface — see "Out of scope." Verification here is at the component
level, the same way `AuditLogIT` verifies `AuditLog` before plan 03 gave it an HTTP surface:

```bash
./mvnw test -Dtest=IdempotencyGuardIT
```

and, to see the shape directly:

```sql
-- after running the test manually once against a local Postgres, or via `make psql`:
SELECT endpoint, key_value, request_hash, response_status, completed_at
FROM platform.idempotency_key ORDER BY created_at DESC LIMIT 5;
```

A full `curl`-based replay demonstration arrives with the next slice, once a real Phase 3 endpoint
exists to wrap in `Idempotency-Key`.

## Open questions

None blocking. The three design forks above are inferred with reasoning given, not asked about,
because each is a small, correctable-in-review choice — flag any of them in review and it is a
change to `IdempotencyGuardImpl`'s internals, not to the published interface or the schema.
