# W-006 — Error model: categories and user-facing mapping

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW — built and checked; waiting for the owner's hand check

## System
Reliability & security

## Objective
Give every failure a category and one pure function that turns it into a message and a recovery action.

## Context
`ApiError` exists (`data/api/errors.ts`) but has no category; 412/422/428/503 and network failures are not modelled (`errors-and-recovery.md`).

## Scope
- `ApiError.category` + `retryAfter` (from the `Retry-After` header)
- network failures (fetch throws, timeout) become `ApiError` with category `network`
- `lib/errors/describe.ts`: category/code → {title, detail, action}
- unit test per row of the table in `errors-and-recovery.md`

## Non-goals
- UI components (W-019)
- reporting errors anywhere (W-080)

## Depends on
W-002.

## Backend endpoints
All — the categories come from `GlobalExceptionHandler.statusFor` (400, 401, 403, 404, 405, 406, 409, 412, 415, 422, 428, 429, 500, 503).

## Business rules
Branch on `code`/category, never `message` (error catalog preamble). 404 means "not found or not yours" (rule F5).

## Server / client
Pure TypeScript usable on both sides; no React.

## Data flow
Both API clients produce `ApiError`; UI reads only `describe(error)`.

## States
Defines the content of every error state.

## Security
Messages never include tokens or request bodies.

## Performance
n/a.

## Accessibility
The strings are what the ErrorState announces.

## Files
- change `src/data/api/errors.ts` (+ test)
- add `src/lib/errors/describe.ts` (+ test)

## Acceptance
- every status the backend returns maps to a category
- `COMMON.IDEMPOTENCY_KEY_CONFLICT` → "wait, retry with the same key"
- 428 is reported as our bug
- tests cover each row

## Tests
Unit (pure functions) — the right level for a mapping table.

## Manual check
`pnpm test src/lib/errors` → all cases pass; read the test names — they list every category with its message.

## Risks
none

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
2026-09-28. Categories and `isTransient` live in `lib/errors/category.ts`, the user-facing table in
`lib/errors/describe.ts` — in `lib` because `lib` sits below `data`; `describe()` takes a plain shape
that `ApiError` fits. `ApiError` gained `category`, `retryAfter` (seconds or HTTP date),
`hasFieldErrors`, `isTransient`, `ApiError.network()` (`WEB.TIMEOUT` / `WEB.UNREACHABLE`) and
`ApiError.fromResponse()` (also reads `X-Correlation-Id`). 502/504 are `network` (ADR-028: only our
proxy answers them). Queries retry once only on transient errors. Tests: one per status the backend
returns and one per table row (every code used exists in the error catalog).
