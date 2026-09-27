# W-083 — Dependency audit gate

## Status
BACKLOG

## System
Quality system

## Objective
Know about vulnerable dependencies before they ship.

## Context
Rule K2.

## Scope
- `pnpm audit --prod --audit-level=high` as `pnpm audit:check`
- document the triage rule (fix, pin, or accept with an ADR)

## Non-goals
- automated update PRs (maybe later)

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
This task is the control.

## Performance
n/a.

## Accessibility
n/a.

## Files
- change `package.json`
- change `docs/web/architecture/dependencies.md`

## Acceptance
- command runs locally and reports clearly

## Tests
n/a.

## Manual check
`pnpm audit:check` → output and exit code.

## Risks
none

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
