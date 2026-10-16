# W-072 — Fiscal years and periods

## Status

REVIEW

## System

Feature modules

## Objective

See fiscal years and periods; close and reopen periods; create the next year.

## Context

Posting into a closed period is refused (test 8 in `CLAUDE.md`).

## Scope

- years list with periods
- _Close period_ / _Reopen_ (confirm dialogs; `ACCOUNTING.CLOSE_PERIOD`)
- _Create fiscal year_

## Non-goals

- year-end closing entries (deferred)

## Depends on

W-022.

## Backend endpoints

- `GET /api/v1/fiscal-years?organizationId*` → 200 `array of FiscalYearView` — ACCOUNTING.READ (filters) @ organization
- `GET /api/v1/fiscal-years/{id}` → 200 `FiscalYearView` — ACCOUNTING.READ (filters) @ organization
- `POST /api/v1/fiscal-years` → 201 `FiscalYearView` — ACCOUNTING.MANAGE_ACCOUNTS @ organization — `Idempotency-Key` optional
- `POST /api/v1/fiscal-periods/{id}/close` → 200 `FiscalPeriodView` — ACCOUNTING.CLOSE_PERIOD @ organization
- `POST /api/v1/fiscal-periods/{id}/reopen` → 200 `FiscalPeriodView` — ACCOUNTING.CLOSE_PERIOD @ organization

## Business rules

Periods OPEN/CLOSED; posting into a closed period → 422 on every document write — the UI must show that message clearly.

## Server / client

Pattern _Detail_ (`ui-ux-patterns.md` §2): server page; action buttons are client leaves.

## Data flow

Door 1 for reads (hydrated where interactive); door 3 for writes via W-013 — master-data `PUT` sends `If-Match: "<version>"`; creates send an optional `Idempotency-Key` per intent (accepted since core plan 19e), so a retried create replays instead of failing with `…CODE_TAKEN`. Invalidate the feature's list and detail keys; `router.refresh()` for server-rendered parts.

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

Close last month → try a stock adjustment dated last month → clear "closed period" message → _Reopen_.

## Risks

Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

—

## Completion notes (plan F7, 2026-10-11)

Fiscal calendar at `/accounting/fiscal`: each year with its monthly periods, create a year (starts the day after the latest by default), close / reopen a period with a confirmation that says what changes. Posting into a closed period is refused on the date field of the journal form with the backend's reason.
