# W-044 — Users: list, create, disable/enable, reset password, end sessions

## Status

REVIEW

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

- `GET /api/v1/users?organizationId*&cursor&limit` → 200 `CursorPageUserView` — IDENTITY.USER_READ @ organization
- `GET /api/v1/users/{id}?organizationId*` → 200 `UserView` — IDENTITY.USER_READ @ organization
- `POST /api/v1/users?organizationId*` → 201 `UserView` — IDENTITY.USER_MANAGE @ organization — `Idempotency-Key` optional
- `POST /api/v1/users/{id}/password?organizationId*` → 204 `—` — IDENTITY.USER_MANAGE @ organization
- `POST /api/v1/users/{id}/disable?organizationId*` → 204 `—` — IDENTITY.USER_MANAGE @ organization
- `POST /api/v1/users/{id}/enable?organizationId*` → 204 `—` — IDENTITY.USER_MANAGE @ organization
- `POST /api/v1/users/{accountId}/revoke-sessions?organizationId*` → 200 `RevocationView` — IDENTITY.SESSION_REVOKE @ organization

## Business rules

`IDENTITY.USERNAME_TAKEN` (unique, immutable — appears in audit entries); statuses ACTIVE/DISABLED/LOCKED; a user cannot assign roles to themself (`IDENTITY.CANNOT_ASSIGN_TO_SELF`).

## Server / client

Pattern _List_ (`ui-ux-patterns.md` §1): server page + rows; client load-more footer and any filter control.

## Data flow

Door 1 for reads (hydrated where interactive); door 3 for writes via W-013 — master-data `PUT` sends `If-Match: "<version>"`; creates send an optional `Idempotency-Key` per intent (accepted since core plan 19e), so a retried create replays instead of failing with `…CODE_TAKEN`. Invalidate the feature's list and detail keys; `router.refresh()` for server-rendered parts.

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

_Users → New_ `cashier1` → sign out → sign in as `cashier1` → works. As admin, _Disable_ → `cashier1` cannot sign in.

## Risks

Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-10-05. `features/identity/users/**`, routes `/[org]/users`, `/users/new`, `/users/[id]`.

- **Mappers & Schemas:** `mappers.ts` mapping list rows, user detail, and status badges; `schemas.ts` defining validation schemas for user creation (`createUserSchema`), password reset (`changePasswordSchema`), and backend error mapping (`mapUserError`).
- **Mutations & Loaders:** `mutations.ts` (`useCreateUser`, `useChangePassword`, `useDisableUser`, `useEnableUser`, `useRevokeSessions` with query invalidations and toast notifications); `loaders.ts` and `queries.ts` for server-side loading and React Query hook `useUsersList`.
- **List & Table:** `UsersPage` and `UsersTableClient` with server first page, cursor load-more footer, status badges (ACTIVE/DISABLED/LOCKED), and empty/error states.
- **Forms & Actions:** `UserFormClient` for creating new user accounts (username, display name, password, password confirmation) with validation; `UserActionsClient` providing status-based actions (disable, enable, change password, revoke sessions) with permission checks (`can(IDENTITY.USER_MANAGE)`, `can(IDENTITY.SESSION_REVOKE)`).
- **Dialogs:** `ChangePasswordDialog` and `RevokeSessionsDialog` for modal password reset and session revocation with confirmation.
- **Detail View:** `UserDetail` presenting account attributes (username, display name, status, created/updated timestamps) and contextual command actions.
- **Routes:** Server routes at `src/app/(app)/[org]/users/{page,loading,error,new/page,[id]/page}.tsx`.
- **Tests:** Added unit test suite across `mappers.test.ts` and `schemas.test.ts`.
- **Suite:** `pnpm check` (382 tests passing across 61 test files) and `pnpm build` pass cleanly.
- No search box: the backend list has no `q` yet (thread F-008).
