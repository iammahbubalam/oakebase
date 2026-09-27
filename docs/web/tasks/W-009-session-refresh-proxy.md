# W-009 — One refresh point: session refresh in proxy.ts

## Status
BLOCKED

## System
Auth & authorization

## Objective
Refresh expired access tokens before any page renders or proxy call runs, in exactly one place.

## Context
Server Components cannot set cookies (`cookies.md`); the backend revokes the whole session if a refresh token is used twice (`auth-and-permissions.md`).

## Scope
- `proxy.ts` matcher includes pages **and** `/api/backend/*`
- read `exp` from `oke_at` (decode only — optimistic); refresh if missing or < 60 s left, via `refreshOnce`
- pass the new access token to the render via request-header override (`NextResponse.next({ request: { headers } })`) and to the browser via `Set-Cookie`
- refresh failure → pages redirect to `/login?next=…`, API calls get 401 and cleared cookies
- remove refresh from the proxy route handler
- tests: concurrent requests share one refresh

## Non-goals
- multi-instance support (Q-19/Q-B09)
- `/me` (W-010)

## Depends on
W-007, W-008; **Q-02**.

## Backend endpoints
`POST /api/v1/auth/refresh` (public, refresh token + `X-Device-Id`).

## Business rules
Refresh tokens rotate; reuse → `IDENTITY.INVALID_SESSION` and the whole family is revoked.

## Server / client
`proxy.ts` (Node.js runtime by default in Next 16) + `lib/session`.

## Data flow
Runs before doors 1–3.

## States
Session state machine in `auth-and-permissions.md`.

## Security
The one place tokens rotate; single-flight per refresh token.

## Performance
At most one refresh per session per ~14 minutes; proxy otherwise only reads cookies.

## Accessibility
n/a.

## Files
- change `src/proxy.ts`
- add `src/lib/session/refresh.ts`, `jwt-exp.ts` (+ tests)
- change `src/app/api/backend/[...path]/route.ts`

## Acceptance
- with `oke_at` deleted in devtools, reloading a page signs you in silently and sets new cookies
- 10 parallel requests with an expired token cause exactly one `/auth/refresh` in the backend log
- a revoked session lands on `/login`

## Tests
Unit: `exp` decoding, single-flight under concurrency (fake timers). Manual log check for the parallel case.

## Manual check
Sign in. DevTools → Application → Cookies → delete `oke_at`. Reload `/` → still signed in, a new `oke_at` appears. In the backend log (`scratchpad/backend.log` or terminal) exactly one `/api/v1/auth/refresh`. Then delete both `oke_at` and `oke_rt` → reload → `/login?next=/`.

## Risks
Prefetches of many links at once all hit `proxy.ts` — single-flight covers them; watch the log.

## Open questions
Q-02, Q-19

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
