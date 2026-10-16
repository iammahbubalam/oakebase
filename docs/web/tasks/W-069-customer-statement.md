# W-069 — Customer statement

## Status

REVIEW

## System

Feature modules

## Objective

A customer's invoices and receipts in date order with the running outstanding balance.

## Context

Read-only; server-rendered.

## Scope

- date range in the URL
- rows link to documents

## Non-goals

- aging (reporting deferred)

## Depends on

W-065.

## Backend endpoints

- `GET /api/v1/customers/{customerId}/statement?organizationId*&from&to` → 200 `array of CustomerStatementLineResponse` — SALES.READ @ organization

## Business rules

`SALES.READ`.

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

- add `src/app/(app)/[org]/customers/[id]/statement/page.tsx`

## Acceptance

- running balance equals the backend's

## Tests

Mapper.

## Manual check

Customer → _Statement_ → invoice then receipt, balance returns to 0.

## Risks

Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

—

## Completion notes (plan F2, 2026-10-11)

Customer statement at `/customers/{id}/statement` (button on the customer page for users who may read money documents): invoices and receipts oldest first with what is still unpaid, links to each document, date-range filter. The running balance is hidden while a start date is set, because it starts at 0 (F-004); the supplier statement got the same shared table and the same rule.
