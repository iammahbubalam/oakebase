# W-007 — Server API client (server-only) with timeouts and correlation ids

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Data architecture

## Objective

Let Server Components call Spring directly and safely: typed, authenticated from the cookie, time-limited, traceable.

## Context

The only client today points at `http://localhost/api/backend` on the server (`client.ts:15`) — a Server Component would call itself. Rule C9.

## Scope

- `data/api/server.ts` (`import "server-only"`): `openapi-fetch` with `baseUrl = OAKEBASE_API_URL`, `Authorization` from `oke_at`, `cache: "no-store"`, `AbortSignal.timeout(10_000)` (value confirmed with the owner), `X-Correlation-Id` generated per request
- non-2xx → `ApiError`
- `lib/session/spring.ts` calls get the same timeout
- unit tests with a stubbed `fetch`

## Non-goals

- refresh (W-009)
- the session DAL (W-010)

## Depends on

W-002, W-006 (so the client can assume the token was refreshed before render).

## Backend endpoints

All `/api/v1/*`, called server-side.

## Business rules

Out-of-scope reads return 404 (not 403) — the client surfaces them as `not_found`.

## Server / client

Server-only module; importing it from client code fails the build.

## Data flow

Door 1 in `data-flow.md`.

## States

n/a.

## Security

Token read server-side only; never logged; correlation id logged on failure.

## Performance

Timeouts prevent a hung backend from hanging page renders.

## Accessibility

n/a.

## Files

- add `src/data/api/server.ts` (+ test)
- change `src/lib/session/spring.ts`

## Acceptance

- a Server Component can `await serverApi.GET("/api/v1/me")`
- a hung backend (simulated) fails in ≤ timeout with category `network`
- importing `data/api/server` in a client file breaks `pnpm build`

## Tests

Unit with stubbed `fetch`: headers set, 401/404/500 → `ApiError` categories, timeout → network.

## Manual check

Temporary page (removed before commit) or the W-010 home page: sign in, open `/` → your display name renders **in the HTML** (View Source shows it, not a loading placeholder).

## Risks

Reading `cookies()` makes routes dynamic — expected for every signed-in page.

## Open questions

Q-02 → decided, ADR-009

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. `data/api/server.ts`: `serverApi` (openapi-fetch) + `unwrap`. Calls Spring directly
with the token from `lib/session/access-token.ts` (`next/headers` stays in session code — rule
F14), a fresh `X-Correlation-Id`, `cache: "no-store"` and a 10 s timeout
(`BACKEND_TIMEOUT_MS` in `lib/config`); `backend-auth.ts` calls got the same timeout. Failures log one
line with method, path, status and correlation id — never the token (tested). The browser client's
base URL is now relative, so server-side misuse fails at once. `pnpm build` found that wrapping
every thrown error hid Next's dynamic-rendering signal; only fetch failures are wrapped now
(ADR-030, tested). Checked: a client file importing `serverApi` fails `pnpm build`; the signed-in
home page carries the user's name in the server HTML.
