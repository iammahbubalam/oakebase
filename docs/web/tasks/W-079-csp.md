# W-079 — Content Security Policy

## Status
BACKLOG

## System
Reliability & security

## Objective
Add a CSP as a second layer against XSS, per Q-18.

## Context
`security.md` → Headers; Next docs `content-security-policy.md` (nonces need dynamic rendering — ours are dynamic anyway).

## Scope
- nonce generation in `proxy.ts`
- `Content-Security-Policy-Report-Only` for one release, then enforcing
- `frame-ancestors 'none'`

## Non-goals
- third-party scripts (none)

## Depends on
W-009.

## Backend endpoints
n/a.

## Business rules
n/a.

## Server / client
Proxy + root layout.

## Data flow
n/a.

## States
n/a.

## Security
This task is the control.

## Performance
Nonces force dynamic rendering — already the case for signed-in pages; check `/login` stays fast.

## Accessibility
n/a.

## Files
- change `src/proxy.ts`, `src/app/layout.tsx`

## Acceptance
- no CSP violations in the console on every existing screen
- an injected inline script is blocked (enforcing mode)

## Tests
E2E: the console has no CSP errors across the Products flow.

## Manual check
DevTools → Console on each screen → no CSP reports. Response headers show the policy.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
Q-18 → decided, ADR-025

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
