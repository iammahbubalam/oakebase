# W-068 — Recurring order templates and today's due deliveries

## Status
BACKLOG

## System
Feature modules

## Objective
Manage standing orders (daily/weekday/month-day/date slots) and prepare today's draft orders from them.

## Context
Plan 14/16: one live template per customer; drafts prepared on demand.

## Scope
- templates per customer (cursor): create, edit (`If-Match`), pause, resume, archive
- slot editor (kind, weekday/monthDay/date, product, unit, quantity; every N weeks; start/end)
- due list for a date + *Prepare drafts* (idempotent)

## Non-goals
- automatic scheduling (none in the backend)

## Depends on
W-062, W-040.

## Backend endpoints
- `GET /api/v1/recurring-order-templates?organizationId*&customerId*&cursor&limit` — List — SALES.READ (filters) @ org
- `GET /api/v1/recurring-order-templates/{id}` — Get one — SALES.READ @ org
- `POST /api/v1/recurring-order-templates` — Create — SALES.MANAGE_TEMPLATES @ org
- `PUT /api/v1/recurring-order-templates/{id}` — Update — SALES.MANAGE_TEMPLATES @ org — `If-Match` required
- `POST /api/v1/recurring-order-templates/{id}/pause` — Pause — SALES.MANAGE_TEMPLATES @ org
- `POST /api/v1/recurring-order-templates/{id}/resume` — Resume — SALES.MANAGE_TEMPLATES @ org
- `POST /api/v1/recurring-order-templates/{id}/archive` — Archive — SALES.MANAGE_TEMPLATES @ org
- `GET /api/v1/recurring-order-templates/due?organizationId*&date*` — Customers due a delivery on a date — SALES.READ (filters) @ org
- `POST /api/v1/recurring-order-templates/due/drafts` — Prepare draft orders for due templates — SALES.SELL (via SalesOrderService, per template warehouse) @ warehouse — `Idempotency-Key` required

## Business rules
`SALES.RECURRING_ORDER_TEMPLATE_EXISTS` (one live per customer), `…NOT_ACTIVE`, `…NOT_PAUSED`, `…ARCHIVED`, `…NOT_DUE`, `SALES.TEMPLATE_SCHEDULE_INVALID`; `SALES.MANAGE_TEMPLATES`; preparing drafts needs `SALES.SELL` at each template's warehouse.

## Server / client
Pattern *Form* (`ui-ux-patterns.md` §3): server page loads options (id + label only); the form is a client leaf.

## Data flow
Door 1 for reads (hydrated where interactive); door 3 for writes via W-013 — master-data `PUT` sends `If-Match: "<version>"`; creates take no `Idempotency-Key` (G-3). Invalidate the feature's list and detail keys; `router.refresh()` for server-rendered parts. *Prepare drafts* is idempotent (key required).

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Organization id from the resolved route, never a form field; buttons hidden by `can()`, the backend decides.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/sales/templates/**`, `…/sales/due/page.tsx`

## Acceptance
- a weekday template appears on the due list for that weekday; prepare twice → one draft per template

## Tests
Unit: slot validation mirror; component: slot editor.

## Manual check
Customer → *Template* every Monday 10 L → *Due* for next Monday lists it → *Prepare drafts* twice → one draft order.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
