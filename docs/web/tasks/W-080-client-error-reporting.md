# W-080 — Client error reporting

## Status
BLOCKED

## System
Reliability & security

## Objective
Report unexpected client errors with route, category, correlation id and app version — never tokens or personal data — to the destination Q-10 chooses.

## Context
Rule M2.

## Scope
- per Q-10: console only, or a small route writing to the server log, or a service

## Non-goals
- analytics

## Depends on
W-019; **Q-10**.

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
Q-10

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
