# W-008 — Harden the browser proxy route

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Reliability & security

## Objective

Keep `/api/backend` the browser's only door to Spring, and make it narrow and honest.

## Context

Audit: it invents an `Idempotency-Key` for every POST (`route.ts:42-44`), accepts any `api/…` path (`:32`), drops `X-Correlation-Id` (`:24-25`), has no timeout.

## Scope

- allow only `api/v1/…`; refuse `api/v1/auth/…` (404)
- **remove** the invented `Idempotency-Key` (the client sends one per intent — W-013)
- forward `X-Correlation-Id` both ways
- timeout to Spring
- abort upstream when the browser disconnects
- stop refreshing here once W-009 moves refresh to `proxy.ts`
- unit tests for each rule

## Non-goals

- caching
- per-feature routes

## Depends on

W-002, W-006.

## Backend endpoints

Pass-through for every `/api/v1/*` except `/api/v1/auth/*`.

## Business rules

Document writes without a key get 428 `COMMON.IDEMPOTENCY_KEY_REQUIRED` from Spring — after this task that surfaces our bug instead of hiding it (rule E1).

## Server / client

Route Handler (server).

## Data flow

Doors 2 and 3 in `data-flow.md`.

## States

n/a.

## Security

Same-origin check on writes stays; path allowlist added; auth endpoints unreachable through the proxy.

## Performance

Streams the response body unchanged (exists).

## Accessibility

n/a.

## Files

- change `src/app/api/backend/[...path]/route.ts`
- add a pure `lib/session/proxy-rules.ts` (+ test) for path/header rules

## Acceptance

- `GET /api/backend/api/v1/auth/refresh` → 404
- a POST without a key reaches Spring without one
- `X-Correlation-Id` visible in the browser's response headers

## Tests

Unit tests on the pure rules; one route test with stubbed `fetch`.

## Manual check

Signed in, in the browser console: `fetch('/api/backend/api/v1/me').then(r=>r.headers.get('x-correlation-id'))` → an id. `fetch('/api/backend/api/v1/auth/logout',{method:'POST'}).then(r=>r.status)` → 404.

## Risks

A screen built before W-013 that relied on the invented key would start failing with 428 — none exists yet.

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. Rules in `lib/session/proxy-rules.ts` (tested): only `/api/v1/…`, never
`/api/v1/auth/…`, no dot segments; allowlisted request/response headers; a well-formed
`X-Correlation-Id` is kept, anything else replaced. The route no longer invents an
`Idempotency-Key`, has a timeout, cancels Spring's work when the browser leaves, and answers
`502 WEB.UNREACHABLE` / `504 WEB.TIMEOUT` when Spring does not answer. Checked live: auth paths and
actuator → 404; `X-Correlation-Id` returned (and a caller's own id echoed by Spring); a document
command without a key now gets Spring's `428 COMMON.IDEMPOTENCY_KEY_REQUIRED` instead of a hidden
invented key.
