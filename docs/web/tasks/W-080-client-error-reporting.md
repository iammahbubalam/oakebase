# W-080 — Client error reporting

## Status

REVIEW

## System

Reliability & security

## Objective

Report unexpected client errors with route, category, correlation id and app version — never tokens or personal data — to the destination Q-10 chooses.

## Context

Rule M2.

## Scope

- `app/api/client-errors/route.ts`: same-origin POST, size-limited, allow-listed fields (route, category, code, correlationId, app version) → one structured server log line (ADR-017)
- `error.tsx`/`global-error.tsx` report through it

## Non-goals

- analytics

## Depends on

W-019.

## Backend endpoints

n/a (or our own route).

## Business rules

n/a.

## Server / client

`error.tsx`/`global-error.tsx` report; a route if chosen.

## Data flow

n/a.

## States

n/a.

## Security

Payload allowlist; no request bodies.

## Performance

Fire-and-forget; never blocks UI.

## Accessibility

n/a.

## Files

- add `src/lib/telemetry/*` (if approved)

## Acceptance

- an uncaught client error appears in the chosen destination with its correlation id

## Tests

Unit: payload redaction.

## Manual check

Trigger a test error (dev-only button) → it appears where Q-10 said.

## Risks

Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions

Q-10 → decided, ADR-017

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

—

## Completion notes (plan F10, 2026-10-11)

`POST /api/client-errors`: same-origin, 2 KiB limit, allow-listed fields (route without query, error class, category, code, correlation id, digest) re-sanitized on the server, one JSON line `client_error` with the app version. Every `error.tsx` and `global-error.tsx` renders `BoundaryError` / reports via `navigator.sendBeacon`, once per error. No message, stack, token or personal data ever leaves the browser. While doing this, six boundaries that took Next's old `reset` prop were corrected to `retry`.
