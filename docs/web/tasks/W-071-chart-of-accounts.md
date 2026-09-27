# W-071 — Chart of accounts

## Status
BACKLOG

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
- `GET /api/v1/accounts?organizationId*&status&cursor&limit` — List — ACCOUNTING.READ (filters) @ org
- `GET /api/v1/accounts/{id}` — Get one — ACCOUNTING.READ @ org
- `POST /api/v1/accounts` — Create — ACCOUNTING.MANAGE_ACCOUNTS @ org
- `PUT /api/v1/accounts/{id}` — Update — ACCOUNTING.MANAGE_ACCOUNTS @ org — `If-Match` required
- `POST /api/v1/accounts/{id}/archive` — Archive — ACCOUNTING.MANAGE_ACCOUNTS @ org
- `POST /api/v1/accounts/{id}/activate` — Activate — ACCOUNTING.MANAGE_ACCOUNTS @ org

## Business rules
`ACCOUNTING.ACCOUNT_CODE_TAKEN` (codes immutable), `…ACCOUNT_ROLE_TAKEN` (one account per role), `…ACCOUNT_PARENT_INVALID` (no cycles), `…ACCOUNT_IN_USE` (cannot archive with postings). Headings are not postable.

## Server / client
Pattern *List* (`ui-ux-patterns.md` §1): server page + rows; client load-more footer and any filter control.

## Data flow
Door 1 for reads (hydrated where interactive); door 3 for writes via W-013 — master-data `PUT` sends `If-Match: "<version>"`; creates take no `Idempotency-Key` (G-3). Invalidate the feature's list and detail keys; `router.refresh()` for server-rendered parts.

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
*Accounting → Chart of accounts* → 5 headings with children → *New* "Rent" under Expenses → appears in the tree.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
