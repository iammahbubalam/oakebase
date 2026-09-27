# W-078 — Streaming and prefetch review of the reference feature

## Status
BACKLOG

## System
Performance

## Objective
Check with real measurements that Products streams, prefetches and navigates as designed.

## Context
`performance.md` levers 2–6; do this once on the reference feature, then it is the template.

## Scope
- no request waterfall on list/detail (server log timings)
- `loading.tsx` shows instantly on navigation
- link prefetch works (Network tab)
- record TTFB/LCP on the list page

## Non-goals
- micro-optimisation

## Depends on
W-034.

## Backend endpoints
Those of the Products tasks.

## Business rules
n/a.

## Server / client
Verifies the boundary procedure produced small client leaves.

## Data flow
Verifies door 1 parallelism.

## States
n/a.

## Security
n/a.

## Performance
This task is the measurement; findings become tasks.

## Accessibility
n/a.

## Files
- change `docs/web/architecture/performance.md` with the measured numbers

## Acceptance
- numbers recorded; any waterfall found has a follow-up task

## Tests
n/a — measurement.

## Manual check
Open Products with DevTools → Performance → reload → LCP recorded; Network shows loaders in parallel (server log timestamps).

## Risks
none

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
