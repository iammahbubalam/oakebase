# W-019 — Route-level states: error, not found, loading, global error, no permission

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Reliability & security

## Objective

Every segment that can fail or be slow has a proper boundary, and the shared state components exist.

## Context

No `error.tsx`, `not-found.tsx`, `loading.tsx` or `global-error.tsx` today (rule G6; Next production checklist).

## Scope

- `app/global-error.tsx` (own `<html>`)
- `app/not-found.tsx` ("Not found or not available to you")
- signed-in `error.tsx` using `describe(error)` with correlation id and _Try again_
- per-module `loading.tsx` skeleton
- `components/patterns/{empty-state,error-state,no-permission}.tsx`

## Non-goals

- error reporting (W-080)

## Depends on

W-006, W-011.

## Backend endpoints

n/a.

## Business rules

404 wording never hints existence (rule F5).

## Server / client

`error.tsx` must be client (Next requirement); the rest server.

## Data flow

Loader errors bubble to the segment boundary.

## States

Defines them.

## Security

Error UI shows code + correlation id, never stack traces.

## Performance

Skeletons match content size (no layout shift).

## Accessibility

Error states use `role="alert"`; focus moves to the heading.

## Files

- add the files listed in Scope

## Acceptance

- stopping the backend and opening a page shows the network error UI with _Try again_
- `/main/catalog/products/<random uuid>` shows the not-found page

## Tests

Component tests for each state component.

## Manual check

Signed in, stop the backend (Ctrl+C) → reload any page → "Can't reach the server" + _Try again_. Start it again → _Try again_ → page loads.

## Risks

none

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. `app/not-found.tsx` and `app/(app)/[org]/not-found.tsx` ("Not found, or not available to
you" — no hint of existence), `app/global-error.tsx`, `app/(app)/[org]/error.tsx`, `[org]/loading.tsx`,
`patterns/{error-state.client,no-permission}.tsx`. **Design decision (ADR-031):** production builds hide
a Server Component's error message, so `error.tsx` could never say "Can't reach the server". Expected
backend failures are therefore handled as values: `data/api/attempt.ts` sends 404 to the not-found page,
401 to /login, and returns any other ApiError as a plain snapshot the page renders with `ErrorState`;
`error.tsx` is for bugs (generic text + digest as reference). Layout and page share
`loadWorkspace()` (once per request). Found and fixed while checking: signing in with the backend down
answered 500 — the login route now answers `502 WEB.UNREACHABLE` with a readable message. Checked live:
backend stopped → "Can't reach the server" + _Try again_; backend started → _Try again_ loads the page;
`/main/catalog/products/<random uuid>` → not-found inside the shell.
