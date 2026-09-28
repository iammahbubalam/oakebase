# W-082 — CI workflow for the web app

## Status
BACKLOG

## System
Quality system

## Objective
Run the web quality gates on every change under `web/`.

## Context
Rules A2, K2, L5 are `[todo: ci]`.

## Scope
- `.github/workflows/web.yml`: pnpm install (frozen), `pnpm check`, `gen:api:check`, `gen:permissions --check`, build, budget, audit
- path filter `web/**`

## Non-goals
- E2E in CI (needs Java + Docker — BACKLOG)

## Depends on
W-001, W-077, W-083, W-084.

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
No secrets needed; `OAKEBASE_API_URL` not required at build.

## Performance
Cache pnpm store; target < 5 min.

## Accessibility
n/a.

## Files
- add `.github/workflows/web.yml` (repo root — the one file outside `web/`, owner approved via Q-16)

## Acceptance
- a PR changing `web/` shows the job green; a lint error turns it red

## Tests
The workflow itself.

## Manual check
Open a PR with a deliberate lint error → CI red → fix → green.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
Q-16 → decided, ADR-023

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
