# W-072 — Fiscal years and periods

## Status
BACKLOG

## System
Feature modules

## Objective
See fiscal years and periods; close and reopen periods; create the next year.

## Context
Posting into a closed period is refused (test 8 in `CLAUDE.md`).

## Scope
- years list with periods
- *Close period* / *Reopen* (confirm dialogs; `ACCOUNTING.CLOSE_PERIOD`)
- *Create fiscal year*

## Non-goals
- year-end closing entries (deferred)

## Depends on
W-022.

## Backend endpoints
- `GET /api/v1/fiscal-years?organizationId*` — List fiscal years — ACCOUNTING.READ (filters) @ org
- `GET /api/v1/fiscal-years/{id}` — Get one fiscal year (with periods) — ACCOUNTING.READ @ org
- `POST /api/v1/fiscal-years` — Create a fiscal year (12 periods) — ACCOUNTING.MANAGE_ACCOUNTS @ org
- `POST /api/v1/fiscal-periods/{id}/close` — Close a fiscal period — ACCOUNTING.CLOSE_PERIOD @ org
- `POST /api/v1/fiscal-periods/{id}/reopen` — Reopen a closed period — ACCOUNTING.CLOSE_PERIOD @ org

## Business rules
Periods OPEN/CLOSED; posting into a closed period → 422 on every document write — the UI must show that message clearly.

## Server / client
Pattern *Detail* (`ui-ux-patterns.md` §2): server page; action buttons are client leaves.

## Data flow
Door 1 for reads (hydrated where interactive); door 3 for writes via W-013 — master-data `PUT` sends `If-Match: "<version>"`; creates take no `Idempotency-Key` (G-3). Invalidate the feature's list and detail keys; `router.refresh()` for server-rendered parts.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Commands shown only when `can(ACCOUNTING.CLOSE_PERIOD, organization)` passes **and** the status allows them; the backend re-checks both.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/accounting/fiscal-years/**`

## Acceptance
- close a period → a document dated in it is refused with the backend's message

## Tests
Component.

## Manual check
Close last month → try a stock adjustment dated last month → clear "closed period" message → *Reopen*.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
