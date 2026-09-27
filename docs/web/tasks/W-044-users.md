# W-044 — Users: list, create, disable/enable, reset password, end sessions

## Status
BACKLOG

## System
Feature modules

## Objective
Manage staff accounts of the organization.

## Context
Users belong to an organization (`POST /users?organizationId`). Usernames are unique and immutable.

## Scope
- list (cursor)
- create (username, display name, initial password)
- detail
- disable/enable
- reset password
- end all sessions (`IDENTITY.SESSION_REVOKE`)

## Non-goals
- self-service password change (no endpoint)
- role assignment (W-045)

## Depends on
W-027.

## Backend endpoints
- `GET /api/v1/users?organizationId*&cursor&limit` — List — IDENTITY.USER_READ @ org
- `GET /api/v1/users/{id}?organizationId*` — Get one — IDENTITY.USER_READ @ org
- `POST /api/v1/users?organizationId*` — Create — IDENTITY.USER_MANAGE @ org
- `POST /api/v1/users/{id}/password?organizationId*` — Reset a user's password — IDENTITY.USER_MANAGE @ org
- `POST /api/v1/users/{id}/disable?organizationId*` — Disable account — IDENTITY.USER_MANAGE @ org
- `POST /api/v1/users/{id}/enable?organizationId*` — Enable account — IDENTITY.USER_MANAGE @ org
- `POST /api/v1/users/{accountId}/revoke-sessions?organizationId*` — End all of a user's sessions — IDENTITY.SESSION_REVOKE @ org

## Business rules
`IDENTITY.USERNAME_TAKEN` (unique, immutable — appears in audit entries); statuses ACTIVE/DISABLED/LOCKED; a user cannot assign roles to themself (`IDENTITY.CANNOT_ASSIGN_TO_SELF`).

## Server / client
Pattern *List* (`ui-ux-patterns.md` §1): server page + rows; client load-more footer and any filter control.

## Data flow
Door 1 for reads (hydrated where interactive); door 3 for writes via W-013 — master-data `PUT` sends `If-Match: "<version>"`; creates take no `Idempotency-Key` (G-3). Invalidate the feature's list and detail keys; `router.refresh()` for server-rendered parts.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Organization id from the resolved route, never a form field; buttons hidden by `can()`, the backend decides. Passwords are never echoed back, never logged, never put in the URL.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/users/**`
- add `src/features/identity/**`

## Acceptance
- create → sign in as the new user works
- disable → that user cannot sign in
- end sessions → the user is signed out on next request

## Tests
Component: forms; password field never pre-filled.

## Manual check
*Users → New* `cashier1` → sign out → sign in as `cashier1` → works. As admin, *Disable* → `cashier1` cannot sign in.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
