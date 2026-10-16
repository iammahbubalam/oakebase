# W-074 — Trial balance and account balance

## Status

REVIEW

## System

Feature modules

## Objective

Show the trial balance for a fiscal year (as of a date) and one account's balance.

## Context

Read-only; test 3 in `CLAUDE.md` guarantees it sums to zero.

## Scope

- trial balance page (year + as-of in the URL)
- account balance on the account detail

## Non-goals

- financial statements, drill-down reports (deferred)

## Depends on

W-071, W-072.

## Backend endpoints

- `GET /api/v1/ledger/trial-balance?organizationId*&fiscalYearId*&asOf` → 200 `array of TrialBalanceRow` — ACCOUNTING.READ @ organization
- `GET /api/v1/ledger/accounts/{accountId}/balance?asOf` → 200 `AccountBalanceView` — ACCOUNTING.READ (filters) @ organization

## Business rules

`ACCOUNTING.READ`; totals are backend values.

## Server / client

Read-only server page (no TanStack).

## Data flow

Door 1 only.

## States

loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security

Organization id from the resolved route, never a form field; buttons hidden by `can()`, the backend decides.

## Performance

Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility

Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files

- add `src/app/(app)/[org]/accounting/trial-balance/page.tsx`

## Acceptance

- debit total equals credit total as shown by the backend

## Tests

Mapper.

## Manual check

_Trial balance_ for the current year → totals equal; after W-073's entry, Cash shows 1000 then 0 after reversal.

## Risks

Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

—

## Completion notes (plan F8, 2026-10-11)

**PARTIAL:** the account balance / account detail screen listed in Scope is **not built** (`GET /ledger/accounts/{id}/balance` and `GET /accounts/{id}` are unused); the trial balance and the journal filtered by account cover the need for now.

Trial balance at `/accounting/trial-balance`: fiscal year and optional "up to" date, accounts that moved, grand totals computed exactly and a statement of whether debits equal credits (shouts if not); each account opens its journal. Account balance as a separate screen is not built: the trial balance and the journal filtered by account cover it.
