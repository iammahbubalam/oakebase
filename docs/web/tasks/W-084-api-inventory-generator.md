# W-084 — `pnpm api:inventory` — regenerate the API inventory

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Quality system

## Objective

Turn the Phase 1 controller scan into a repeatable script so `api-inventory.md` never goes stale.

## Context

Phase 1 built the inventory with a one-off script (`api-inventory.md` → Regenerating).

## Scope

- `web/scripts/api-inventory.py` (Python 3 — already a project tool: `scripts/demo/load_demo.py`) reading `openapi.json` and `core/**/internal/web/*Controller.java`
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

- add `web/scripts/api-inventory.py`
- change `package.json`, `docs/web/architecture/api-inventory.md` (markers)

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

2026-09-28 (built early, during the backend re-sync — the Phase 1 one-off script had been lost
with the temp folder). `web/scripts/api-inventory.py` (Python 3, already used by the backend's demo
loader) joins `openapi.json` with a controller + service scan, detects permission **and** scope
automatically (follows same-class helpers and other services' `require*` helpers), and rewrites the
tables between markers in `api-inventory.md`. `pnpm api:inventory` writes, `pnpm api:inventory:check`
fails when stale (part of `pnpm check`). 183 operations, 0 spec-only, 0 controller-only.
