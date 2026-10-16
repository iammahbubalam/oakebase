# W-071 — Chart of accounts

## Status

REVIEW

## System

Feature modules

## Objective

Browse and maintain the organization's accounts (the chart created automatically with the company).

## Context

Core plan 18b gives every organization a 29-account standard chart; roles map automated postings.

## Scope

- list (cursor) with status filter, shown as a tree by `parentId`
- create/edit (`If-Match`), archive/activate
- role column (which automated posting lands here)

## Non-goals

- deleting accounts (never)
- financial statements (deferred)

## Depends on

W-027.

## Backend endpoints

- `GET /api/v1/accounts?organizationId*&status&cursor&limit` → 200 `CursorPageAccountView` — ACCOUNTING.READ (filters) @ organization
- `GET /api/v1/accounts/{id}` → 200 `AccountView` — ACCOUNTING.READ (filters) @ organization
- `POST /api/v1/accounts` → 201 `AccountView` — ACCOUNTING.MANAGE_ACCOUNTS @ organization — `Idempotency-Key` optional
- `PUT /api/v1/accounts/{id}` → 200 `AccountView` — ACCOUNTING.MANAGE_ACCOUNTS @ organization — `If-Match` **required**
- `POST /api/v1/accounts/{id}/archive` → 200 `AccountView` — ACCOUNTING.MANAGE_ACCOUNTS @ organization
- `POST /api/v1/accounts/{id}/activate` → 200 `AccountView` — ACCOUNTING.MANAGE_ACCOUNTS @ organization

## Business rules

`ACCOUNTING.ACCOUNT_CODE_TAKEN` (codes immutable), `…ACCOUNT_ROLE_TAKEN` (one account per role), `…ACCOUNT_PARENT_INVALID` (no cycles), `…ACCOUNT_IN_USE` (cannot archive with postings). Headings are not postable.

## Server / client

Pattern _List_ (`ui-ux-patterns.md` §1): server page + rows; client load-more footer and any filter control.

## Data flow

Door 1 for reads (hydrated where interactive); door 3 for writes via W-013 — master-data `PUT` sends `If-Match: "<version>"`; creates send an optional `Idempotency-Key` per intent (accepted since core plan 19e), so a retried create replays instead of failing with `…CODE_TAKEN`. Invalidate the feature's list and detail keys; `router.refresh()` for server-rendered parts.

## States

loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security

Organization id from the resolved route, never a form field; buttons hidden by `can()`, the backend decides.

## Performance

Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility

Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files

- add `src/app/(app)/[org]/accounting/accounts/**`
- add `src/features/accounting/**`

## Acceptance

- tree shows the 29 standard accounts; archive of a used account → message

## Tests

Unit: tree building from a flat page set.

## Manual check

_Accounting → Chart of accounts_ → 5 headings with children → _New_ "Rent" under Expenses → appears in the tree.

## Risks

Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

—

## Completion notes (plan F7, 2026-10-11)

Chart of accounts at `/accounting/accounts`: the whole chart as a tree in reading order (headings marked), status filter, create / edit (`If-Match`, stale banner) / archive / activate in dialogs. Code, type and normal balance are fixed after creation; choosing a type suggests its usual balance; a role another account holds shows "used by …" and cannot be chosen; an account cannot be its own parent.
