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
- `GET /api/v1/roles?organizationId*&cursor&limit` → 200 `CursorPageRoleView` — IDENTITY.ROLE_READ @ organization
- `GET /api/v1/roles/{id}?organizationId*` → 200 `RoleView` — IDENTITY.ROLE_READ @ organization
- `POST /api/v1/roles?organizationId*` → 201 `RoleView` — IDENTITY.ROLE_MANAGE, IDENTITY.ROLE_READ @ organization — `Idempotency-Key` optional
- `PUT /api/v1/roles/{id}?organizationId*` → 200 `RoleView` — IDENTITY.ROLE_MANAGE, IDENTITY.ROLE_READ @ organization — `If-Match` **required**
- `POST /api/v1/roles/{id}/archive?organizationId*` → 204 `—` — IDENTITY.ROLE_MANAGE @ organization
- `GET /api/v1/users/{accountId}/roles?organizationId*` → 200 `array of AssignmentView` — IDENTITY.USER_READ @ organization
- `POST /api/v1/users/{accountId}/roles` → 200 `AssignmentView` — IDENTITY.ROLE_ASSIGN — `Idempotency-Key` optional
- `DELETE /api/v1/users/{accountId}/roles/{assignmentId}` → 204 `—` — IDENTITY.ROLE_ASSIGN (filters)

## Business rules
`IDENTITY.ROLE_EXCEEDS_YOUR_PERMISSIONS` (cannot grant what you don't hold), `IDENTITY.PERMISSIONS_RESTRICTED` (IDENTITY.* only by super admin), `IDENTITY.ROLE_EMPTY`, `IDENTITY.ROLE_IN_USE` (archive), `IDENTITY.ASSIGNMENT_EXISTS`, `IDENTITY.SCOPE_NOT_FOUND`, `IDENTITY.CANNOT_ASSIGN_TO_SELF`.

## Server / client
Pattern *Form* (`ui-ux-patterns.md` §3): server page loads options (id + label only); the form is a client leaf. The permission picker (≈46 checkboxes) is a client leaf.

## Data flow
Door 1 for reads (hydrated where interactive); door 3 for writes via W-013 — master-data `PUT` sends `If-Match: "<version>"`; creates send an optional `Idempotency-Key` per intent (accepted since core plan 19e), so a retried create replays instead of failing with `…CODE_TAKEN`. Invalidate the feature's list and detail keys; `router.refresh()` for server-rendered parts.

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
- *Cashier* (`SALES.READ` + `SALES.SELL`) assigned at warehouse WH-MAIN → the user sees and sells only WH-MAIN's orders (warehouse-scoped reads, core plan 19f.3); invoices and receipts stay hidden (organization-only money documents)
- granting a permission you lack → backend message shown
- assigning at warehouse scope shows the warehouse's code and name (`scopeCode`/`scopeName`)

## Tests
Unit: picker grouping from the generated constants; component: scope selector.

## Manual check
*Roles → New* "Cashier" with `SALES.READ`, `SALES.SELL` → assign to a new user at warehouse WH-MAIN → sign in as that user → *Sales* shows only WH-MAIN's orders; opening another warehouse's order by URL → "Not found or not available to you".

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
