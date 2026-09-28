# W-024 — Login page review

## Status
BACKLOG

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
—
