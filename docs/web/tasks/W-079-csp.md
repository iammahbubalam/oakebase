# W-079 — Content Security Policy

## Status

REVIEW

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

## Completion notes (plan F10, 2026-10-11)

Content-Security-Policy in `proxy.ts` (`lib/security/csp.ts`): per-request nonce, `script-src 'self' 'nonce-…' 'strict-dynamic'`, `default-src 'self'`, `frame-ancestors 'none'`, `form-action 'self'`, `object-src 'none'`, no third-party origin; `unsafe-eval` in development only; inline styles allowed (the toast and popup libraries add them at runtime and cannot carry the nonce — they cannot run script). Enforcing by default; `CSP_MODE=report-only` reports without blocking. Every page is rendered per request (`dynamic = "force-dynamic"` in the root layout): a prerendered page has no nonce and its scripts would be refused. Every e2e test now fails on any CSP violation (`e2e/support/test.ts`); `csp.spec.ts` proves the header, the per-request nonce, and that an inline handler and a parser-inserted script do not run.
