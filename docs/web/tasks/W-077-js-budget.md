# W-077 — Client JavaScript budget check

## Status
BACKLOG

## System
Performance

## Objective
Measure client JS per page on every build and fail when a page exceeds its budget.

## Context
Measured by hand in Phase 1 (`/` 218 KiB, `/login` 312 KiB gzip); rule I2: measure before optimising.

## Scope
- `scripts/js-budget.mjs`: after `next build`, sum gzip sizes of chunks per route (from the build manifest)
- budgets per page type from `performance.md`
- `pnpm budget` script; CI step in W-082

## Non-goals
- optimising pages (separate tasks when the check fails)

## Depends on
W-001.

## Backend endpoints
n/a.

## Business rules
n/a.

## Server / client
n/a.

## Data flow
n/a.

## States
n/a.

## Security
n/a.

## Performance
This task is the measurement.

## Accessibility
n/a.

## Files
- add `web/scripts/js-budget.mjs`, `web/js-budget.json`
- change `package.json`

## Acceptance
- reproduces the Phase 1 numbers within 5 %
- fails with a readable table when over budget

## Tests
Run against the current build.

## Manual check
`pnpm build && pnpm budget` → a table per route with KiB and ✓/✗.

## Risks
Next's manifest format may differ in 16.3 — verify against `.next/` before relying on it.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
