# W-026 — End-to-end test harness against the real backend

## Status
BACKLOG

## System
Quality system

## Objective
Run Playwright tests against a real Spring backend on a throwaway database, with helpers to sign in and create data through the API.

## Context
Rule L3: never against mocks of the backend. `@playwright/test` is installed but unused.

## Scope
- `web/playwright.config.ts` (base URL, one worker to start)
- `web/e2e/support/`: sign-in helper (UI once, then storage state), API helper that creates data with unique codes
- a documented way to start backend + web on a throwaway DB
- one smoke test: sign in → home → sign out

## Non-goals
- CI execution (needs Java + Docker in the runner — BACKLOG)

## Depends on
W-023.

## Backend endpoints
`POST /api/v1/auth/login` (via our route); data creation endpoints per test.

## Business rules
Each test owns its data; no reliance on seed data beyond the bootstrap admin.

## Server / client
n/a.

## Data flow
n/a.

## States
n/a.

## Security
The throwaway admin password comes from an environment variable, never committed.

## Performance
Measure suite time; keep the smoke under 30 s.

## Accessibility
Add `@axe-core/playwright`? — new dev dependency, ask first (not in scope).

## Files
- add `web/playwright.config.ts`, `web/e2e/**`
- change `package.json` scripts

## Acceptance
- `pnpm e2e` passes locally with the backend running on `oakebase_web`

## Tests
This task is the test harness.

## Manual check
Start the backend on the throwaway DB and `pnpm dev`; run `OAKEBASE_E2E_PASSWORD=… pnpm e2e` → 1 passed.

## Risks
Flaky timing — use Playwright's auto-waiting, never fixed sleeps.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
