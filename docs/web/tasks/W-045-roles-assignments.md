# W-045 — Roles and role assignments

## Status
BACKLOG

## System
Feature modules

## Objective
Create and edit roles as permission sets, and assign them to users at an organization, branch or warehouse.

## Context
Authorization = permission AND scope (spec §12). Role editing is powerful; the backend limits it.

## Scope
- roles list (cursor), detail, create/edit (`If-Match` required), archive
- permission picker grouped by module, from generated constants with catalog descriptions
- user's assignments list; assign (role + scope type + scope) ; revoke

## Non-goals
- system role editing (backend forbids — `IDENTITY.ROLE_IS_SYSTEM`)

## Depends on
W-044, W-010.

## Backend endpoints
- `GET /api/v1/roles?organizationId*&cursor&limit` — List — IDENTITY.ROLE_READ @ org
- `GET /api/v1/roles/{id}?organizationId*` — Get one — IDENTITY.ROLE_READ @ org
- `POST /api/v1/roles?organizationId*` — Create — IDENTITY.ROLE_MANAGE @ org
- `PUT /api/v1/roles/{id}?organizationId*` — Update — IDENTITY.ROLE_MANAGE @ org — `If-Match` required
- `POST /api/v1/roles/{id}/archive?organizationId*` — Archive — IDENTITY.ROLE_MANAGE @ org
- `GET /api/v1/users/{accountId}/roles?organizationId*` — List — IDENTITY.USER_READ @ org
- `POST /api/v1/users/{accountId}/roles` — Assign a role at a scope — IDENTITY.ROLE_ASSIGN @ org
- `DELETE /api/v1/users/{accountId}/roles/{assignmentId}` — Revoke — IDENTITY.ROLE_ASSIGN @ org

## Business rules
`IDENTITY.ROLE_EXCEEDS_YOUR_PERMISSIONS` (cannot grant what you don't hold), `IDENTITY.PERMISSIONS_RESTRICTED` (IDENTITY.* only by super admin), `IDENTITY.ROLE_EMPTY`, `IDENTITY.ROLE_IN_USE` (archive), `IDENTITY.ASSIGNMENT_EXISTS`, `IDENTITY.SCOPE_NOT_FOUND`, `IDENTITY.CANNOT_ASSIGN_TO_SELF`.

## Server / client
Pattern *Form* (`ui-ux-patterns.md` §3): server page loads options (id + label only); the form is a client leaf. The permission picker (≈46 checkboxes) is a client leaf.

## Data flow
Door 1 for reads (hydrated where interactive); door 3 for writes via W-013 — master-data `PUT` sends `If-Match: "<version>"`; creates take no `Idempotency-Key` (G-3). Invalidate the feature's list and detail keys; `router.refresh()` for server-rendered parts.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Organization id from the resolved route, never a form field; buttons hidden by `can()`, the backend decides. The picker shows only permissions the current user holds (mirrors ROLE_EXCEEDS_YOUR_PERMISSIONS) — the backend still decides.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/users/roles/**`, assignments section on the user page

## Acceptance
- *Sales reader* (`SALES.READ`) at the organization + *Cashier* (`SALES.SELL`) at WH-MAIN → the user sees all orders but *Confirm*/*Deliver* only on WH-MAIN's
- granting a permission you lack → backend message shown
- the assignment form explains that sales/purchasing READ is checked at the organization (a warehouse-level READ grant does not let a user open orders — `SalesOrderService.requireReadVisible`)

## Tests
Unit: picker grouping from the generated constants; component: scope selector.

## Manual check
*Roles → New* "Sales reader" (`SALES.READ`) and "Cashier" (`SALES.SELL`) → assign *Sales reader* to `cashier1` at the organization and *Cashier* at warehouse WH-MAIN → sign in as `cashier1` → *Sales* visible; an order from another warehouse opens but shows no *Confirm*.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
Q-B01 (a warehouse-only cashier has no organization in `/me` yet)

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
