# W-024 — Login page review

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Auth & authorization

## Objective

Keep the good split (server page, client form) and fix the gaps.

## Context

Audit: shows backend message but no correlation id on unexpected errors; zod costs 110 KiB here; client navigation after login.

## Scope

- rename to `login-form.client.tsx` with reason comment
- unexpected errors show `describe(error)` + correlation id
- rate-limit message uses `Retry-After`
- after success, full navigation to `safeNext(next)`
- apply the Q-12 decision

## Non-goals

- password reset (not in the backend for self-service)

## Depends on

W-006, W-017.

## Backend endpoints

`POST /api/auth/login` (our route) → `POST /api/v1/auth/login` (rate-limited, `IDENTITY.INVALID_CREDENTIALS`, 429 `COMMON.RATE_LIMITED`).

## Business rules

Repeated failures lock the account temporarily (`IDENTITY.INVALID_CREDENTIALS` description).

## Server / client

Server page; client form leaf.

## Data flow

Door: our auth route only.

## States

idle, submitting, wrong credentials, rate limited (countdown), unexpected (correlation id).

## Security

`safeNext` on redirect; same-origin check on the route (exists).

## Performance

Login JS budget ≤ 150 KiB (`performance.md`).

## Accessibility

Autocomplete attributes (exist), errors announced, focus to the error.

## Files

- change `src/app/(auth)/login/*`

## Acceptance

- wrong password → message; 6 quick wrong attempts → rate-limit message with seconds
- login page JS within budget

## Tests

Component: states.

## Manual check

`/login` → wrong password → "username or password is incorrect" → keep trying quickly → "Too many attempts — wait N seconds". Correct password with `?next=/main/catalog/products` → lands there.

## Risks

none

## Open questions

Q-12 → decided, ADR-019

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. `signIn()` returns the app's `ApiError`; our login route passes on `Retry-After`. The form:
wrong credentials → "The username or password is incorrect." under _Password_, password cleared and
focused, username kept; rate limited → "wait N seconds" counting down the backend's `Retry-After`,
button disabled until then; server down → "Can't reach the server."; anything else → `describe()` +
reference; success → full page load to `safeNext(next)`. **No schema library on this page** —
react-hook-form's own rules for two required fields (zod was the biggest thing on it).
**Found and fixed (ADR-033):** every user shared one sign-in rate-limit bucket because our server did
not forward the caller's address; now all server-to-Spring calls forward `X-Forwarded-For` and
`User-Agent`. Verified live: 22 wrong sign-ins from one address → 429 + `Retry-After: 55`; another
address at the same moment → 200. **Budgets (ADR-034):** measured on a production build — framework
floor ≈157 KiB gzip; login 224 → **215 KiB** (29 KiB own) after removing zod and moving the toast host
into the signed-in layout; `"sideEffects": ["*.css"]` also cut the Products list 292 → 254 KiB. The
original 150 KiB login budget was below the framework floor; budgets now cap page-specific code.
Tests: 6 component tests (states, countdown, full navigation); the e2e smoke checks the wrong-password
behaviour.
