# W-042 — Customer interaction timeline

## Status
BACKLOG

## System
Feature modules

## Objective
Log and review visits, calls, emails and meetings with a customer.

## Context
The CRM seed; list is cursor-paged, newest first (core plan 18c).

## Scope
- timeline (cursor, newest first)
- log an interaction (type, business date/time, notes)
- edit, delete

## Non-goals
- reminders, tasks

## Depends on
W-040, W-020.

## Backend endpoints
- `GET /api/v1/customers/{customerId}/interactions?cursor&limit` — List — CUSTOMER.READ @ org
- `POST /api/v1/customers/{customerId}/interactions` — Create — CUSTOMER.MANAGE @ org
- `PUT /api/v1/customers/{customerId}/interactions/{interactionId}` — Update — CUSTOMER.MANAGE @ org — `If-Match` required
- `DELETE /api/v1/customers/{customerId}/interactions/{interactionId}` — Delete (child row) — CUSTOMER.MANAGE @ org

## Business rules
Types VISIT/CALL/EMAIL/MEETING/OTHER; `occurredAt` is business time in the organization's timezone.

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
- add `src/features/customer/components/interactions*`

## Acceptance
- new entry appears on top; load more for older ones

## Tests
Component: timeline states.

## Manual check
Customer page → *Log call* "asked for price list" → appears on top with today's date in Dhaka time.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
