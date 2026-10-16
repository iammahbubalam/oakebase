# W-077 — Client JavaScript budget check

## Status

REVIEW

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

## Completion notes (plan F10, 2026-10-11)

`pnpm budget` (`scripts/js-budget.mjs`): after `pnpm build`, the gzip size of the distinct client chunks each page loads (framework root files + the page's client-reference manifest), checked against a budget per page type (login 240, simple 280, list 300, form 320 KiB). Measured 2026-10-11 on Next 16.3.8: login 202, home 160, lists 252–264, forms 251–265, heaviest detail page `/customers/[id]` 271 KiB. 82 pages, none over. Run by the CI workflow after the build. The classification and budgets are unit-tested.
