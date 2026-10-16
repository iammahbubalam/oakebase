# W-068 — Recurring order templates and today's due deliveries

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW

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
- `GET /api/v1/recurring-order-templates?organizationId*&customerId*&cursor&limit` → 200 `CursorPageRecurringOrderTemplateResponse` — SALES.READ (filters) @ organization
- `GET /api/v1/recurring-order-templates/{id}` → 200 `RecurringOrderTemplateResponse` — SALES.READ (filters) @ organization
- `POST /api/v1/recurring-order-templates` → 201 `RecurringOrderTemplateResponse` — SALES.MANAGE_TEMPLATES @ organization — `Idempotency-Key` optional
- `PUT /api/v1/recurring-order-templates/{id}` → 200 `RecurringOrderTemplateResponse` — SALES.MANAGE_TEMPLATES @ organization — `If-Match` **required**
- `POST /api/v1/recurring-order-templates/{id}/pause` → 200 `RecurringOrderTemplateResponse` — SALES.MANAGE_TEMPLATES @ organization
- `POST /api/v1/recurring-order-templates/{id}/resume` → 200 `RecurringOrderTemplateResponse` — SALES.MANAGE_TEMPLATES @ organization
- `POST /api/v1/recurring-order-templates/{id}/archive` → 200 `RecurringOrderTemplateResponse` — SALES.MANAGE_TEMPLATES @ organization
- `GET /api/v1/recurring-order-templates/due?organizationId*&date*` → 200 `array of DueDeliveryResponse` — SALES.READ (filters) @ organization
- `POST /api/v1/recurring-order-templates/due/drafts` → 200 `PreparedDraftsResponse` — SALES.SELL @ each template's warehouse (checked in `SalesOrderService.planDraft`) — `Idempotency-Key` **required**

## Business rules
`SALES.RECURRING_ORDER_TEMPLATE_EXISTS` (one live per customer), `…NOT_ACTIVE`, `…NOT_PAUSED`, `…ARCHIVED`, `…NOT_DUE`, `SALES.TEMPLATE_SCHEDULE_INVALID`; `SALES.MANAGE_TEMPLATES`; preparing drafts needs `SALES.SELL` at each template's warehouse.

## Server / client
Pattern *Form* (`ui-ux-patterns.md` §3): server page loads options (id + label only); the form is a client leaf.

## Data flow
Door 1 for reads (hydrated where interactive); door 3 for writes via W-013 — master-data `PUT` sends `If-Match: "<version>"`; creates send an optional `Idempotency-Key` per intent (accepted since core plan 19e), so a retried create replays instead of failing with `…CODE_TAKEN`. Invalidate the feature's list and detail keys; `router.refresh()` for server-rendered parts. *Prepare drafts* is idempotent (key required).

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

## Completion notes (plan F5, 2026-10-11)
Standing orders at `/customers/{id}/standing-order` (button on the customer page): create (warehouse, branch, first/last day, deliveries by kind — every day, a weekday, a day of the month, one date — each with product and quantity), edit with `If-Match` (stale warning), pause / resume / archive with confirmation, earlier archived ones as history. **Due deliveries** at `/sales/due` (Sales hub card; link from the Home card): a date, what is due, tick and **Prepare draft orders** (one Idempotency-Key per press), rows already prepared link to their order. The backend allows one live standing order per customer; branch and warehouse cannot be changed after creating.
