# Plan 03 — audit log read API, Retry-After

Status: draft for review · 2026-09-02 · no code written yet

## Why this plan exists

Prompted by a request to overhaul rate limiting, audit logging and exception handling as
"production-grade" infrastructure — assuming a horizontally-scaled, multi-tenant, Redis-backed
system with self-service registration and password reset. None of that matches this deployment:
single instance (`docker-compose.yml`, no replicas), single-tenant per business (rule: no tenant
machinery), staff accounts created by an administrator (no signup flow to rate-limit), and Redis is
explicitly on the "do not add" list. Building toward that prompt's assumptions would violate
standing rules rather than harden the system.

What the prompt got right, and what survives contact with the actual codebase: exception handling
and audit *writing* were already rebuilt this session (see PROGRESS.md, 2026-09-02 entries) and hold
up against the checklist. Rate limiting on `/api/v1/auth/**` is real, in-process, proxy-aware, and
fails closed — correct for one instance. Two genuine gaps remain, confirmed by asking rather than
guessing:

1. **No way to read the audit log.** `IDENTITY.AUDIT_READ` existed as a permission checked by
   nothing and was removed as dead code this morning. This plan is what should have stood behind it.
2. **`429` responses carry no `Retry-After`.** A client has no way to know when to try again short of
   guessing the window.

Confirmed with the human: audit read is **super-admin only, unscoped** — no new permission, no
per-organization filtering, matching how `SUPER_ADMIN` already bypasses every other check. Rate
limiting stays auth-only; every other endpoint already requires a bearer token, so there is no
unauthenticated cost surface beyond login to bound yet. Widening it to per-account quotas on
authenticated writes is a real feature, not a gap — separate slice if wanted later.

## In scope

- `GET /api/v1/audit-log` — paginated, newest first, super-admin only. Optional filters:
  `actorId`, `entityType`, `entityId` (each already indexed).
- `Retry-After` header on `429 COMMON.RATE_LIMITED` responses, computed from the caller's actual
  remaining window rather than a hardcoded constant.

## Out of scope

- Redis, any distributed rate-limit coordination, per-instance metrics — no second instance exists.
- Per-organization or per-user audit scoping, a new `AUDIT_READ` permission — decided against.
- Rate limiting beyond `/api/v1/auth/**` — decided against, for now.
- Self-service registration / password reset rate limits — no such endpoints exist in this app.
- Audit retention/deletion policy — the table is small and young; revisit when it isn't.
- A generic cursor-pagination framework — this is the first paginated endpoint in the API. One
  endpoint does not justify an abstraction; the response shape is local to this controller.

## Schema

No migration. `platform.audit_log` already has everything needed and the indexes this query uses
(`audit_log_entity_idx`, `audit_log_actor_idx`) already exist from V1. The base "everything, newest
first" listing cursors on `id` — UUIDv7 is time-ordered, so the primary key index serves it with no
new index.

## API surface

```
GET /api/v1/audit-log?limit=50&cursor={id}&actorId={uuid}&entityType={str}&entityId={uuid}
```

- `limit`: default 50, capped at 200 (same convention as `UserService.MAX_PAGE_SIZE`).
- `cursor`: the `id` of the last row from the previous page; omitted for the first page.
- Response: `{ "entries": [...], "nextCursor": "<uuid>" | null }`.
- Each entry: `id, occurredAt, actorId, action, entityType, entityId, branchId, correlationId,
  reason`. **`before_state`/`after_state` are excluded** — they can carry whatever a module chose to
  put there, and this is a listing endpoint, not a per-record detail view. A follow-up `GET
  /api/v1/audit-log/{id}` returning the full row including before/after is easy to add later and is
  left out here to keep this slice to one thing.

## Authorization

```java
if (!authorization.current().superAdmin()) {
    throw new DomainException(CommonError.FORBIDDEN, "Only a super admin may read the audit log.");
}
```

Mirrors the existing precedent in `OrganizationService.create`. No new permission enum entry, no
scope check — matches how `SUPER_ADMIN` already works everywhere else in this codebase.

## Files, by path

| File | Purpose |
|---|---|
| `platform/internal/audit/AuditLogQuery.java` (new) | `@Transactional(readOnly = true)` service; `JdbcTemplate` query with cursor/limit/filters; the authorization check above |
| `platform/internal/web/AuditLogController.java` (new) | `GET /api/v1/audit-log`; maps query params → service call → response record |
| `platform/internal/security/AuthRateLimiter.java` (edit) | add `secondsUntilReset(String clientKey)` |
| `platform/internal/security/AuthRateLimitFilter.java` (edit) | pass `retryAfterSeconds` into the `DomainException` details map |
| `platform/internal/web/GlobalExceptionHandler.java` (edit) | when `errorCode() == RATE_LIMITED` and details carries `retryAfterSeconds`, set the `Retry-After` header |

No new `ErrorCode` — `CommonError.FORBIDDEN` and `CommonError.RATE_LIMITED` already say exactly
these things.

## Tests, and which of the nine they touch

- **Test 6 (authorization negative):** a non-super-admin staff account gets `403 FORBIDDEN` from
  `GET /api/v1/audit-log`; a super admin gets `200` with entries. Seeded with raw SQL rows, not
  through the write path being tested — per the guide's rule for `api/query`.
- Pagination: three pages requested with `limit=2` across 5 seeded rows return the rows in
  `occurred_at` order with no overlap and no gap; `nextCursor` is `null` on the last page.
- Filters: `actorId` and `entityType` each narrow the result set correctly against rows that would
  otherwise be included.
- `Retry-After`: hit the limiter to its ceiling, assert the header is present, is a positive integer,
  and is `<=` the configured window in seconds. A second request before the header's value has
  elapsed is still refused (proves the number isn't just decorative).
- Mutation check on both: delete the authorization guard and confirm the authorization test goes
  red; delete the `Retry-After` header write and confirm that test goes red.

## How the human verifies it by hand

```bash
# as a non-super-admin — expect 403
curl -s -o /dev/null -w '%{http_code}\n' \
  -H "Authorization: Bearer $STAFF_TOKEN" \
  http://localhost:8080/api/v1/audit-log

# as the super admin — expect 200 and a JSON page
curl -s -H "Authorization: Bearer $ADMIN_TOKEN" \
  'http://localhost:8080/api/v1/audit-log?limit=5' | jq .

# trip the rate limiter, then check the header
for i in $(seq 1 25); do
  curl -s -o /dev/null -D - http://localhost:8080/api/v1/auth/login \
    -H 'Content-Type: application/json' -d '{"username":"x","password":"y"}' \
    | grep -i retry-after
done
```

## Open questions

None blocking. Noted for later, not now: a per-record detail endpoint carrying `before_state`/
`after_state`; audit retention once the table has real volume; per-account write-rate quotas if a
concrete abuse case shows up.
