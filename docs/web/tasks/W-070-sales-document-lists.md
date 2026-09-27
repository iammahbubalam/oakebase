# W-070 — Sales document lists (deliveries, invoices, receipts)

## Status
BLOCKED

## System
Feature modules

## Objective
Find sales documents without knowing their id.

## Context
No list endpoints exist (G-1).

## Scope
- one list per document type with the filters core plan 18e provides

## Non-goals
- —

## Depends on
**core plan 18e** (Q-B08); Q-B07.

## Backend endpoints
To be added by core plan 18e (`GET /deliveries`, `/sales-invoices`, `/customer-receipts`).

## Business rules
`SALES.READ`.

## Server / client
Pattern *List* (`ui-ux-patterns.md` §1): server page + rows; client load-more footer and any filter control.

## Data flow
Door 1 + 2.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Organization id from the resolved route, never a form field; buttons hidden by `can()`, the backend decides.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add list routes under `src/app/(app)/[org]/sales/*`

## Acceptance
- each list pages with the shared pattern

## Tests
Component.

## Manual check
After 18e: *Sales → Invoices* lists W-064's invoice.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
Q-B07, Q-B08

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
