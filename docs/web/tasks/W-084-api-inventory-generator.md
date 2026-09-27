# W-084 — `pnpm api:inventory` — regenerate the API inventory

## Status
BACKLOG

## System
Quality system

## Objective
Turn the Phase 1 controller scan into a repeatable script so `api-inventory.md` never goes stale.

## Context
Phase 1 built the inventory with a one-off script (`api-inventory.md` → Regenerating).

## Scope
- `web/scripts/api-inventory.mjs` (or Python via `uv`? — Node preferred: no new tool) reading `openapi.json` and `core/**/internal/web/*Controller.java`
- writes the tables section of `docs/web/architecture/api-inventory.md`

## Non-goals
- replacing the hand-written gaps section

## Depends on
W-001.

## Backend endpoints
All.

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
n/a.

## Accessibility
n/a.

## Files
- add `web/scripts/api-inventory.mjs`
- change `package.json`

## Acceptance
- regenerating on an unchanged backend produces no diff

## Tests
Run twice; compare.

## Manual check
`pnpm api:inventory` → `git diff docs/web/architecture/api-inventory.md` is empty.

## Risks
It reads `core/` (read-only) — allowed: this chat never edits `core/`.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
