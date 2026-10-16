# W-045 — Roles and role assignments

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW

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
- Permission catalog & grouping: Defined `MODULE_PERMISSIONS` grouping all 46 permissions by domain with titles, codes, and catalog descriptions. Unit tested in `permissions.test.ts`.
- Mappers: Implemented `toRoleRow`, `toRoleDetail`, `toAssignmentRow`, `SCOPE_TYPE_LABELS`; unit-tested in `mappers.test.ts`.
- Schemas: Implemented `roleFormSchema` (with code, name, description, and permissions array validation), `assignRoleSchema` (with role, scope type, and scope ID validation), defaults, request builders, and error code mappings; unit-tested in `schemas.test.ts`.
- Cache keys: `rolesKeys.all`, `list`, `detail`, `assignments`.
- Mutations: Implemented `useCreateRole` (with Idempotency-Key), `useUpdateRole` (with If-Match versioning), `useArchiveRole`, `useAssignRole` (with Idempotency-Key), and `useRevokeRoleAssignment`.
- Loaders & Queries: Implemented `loadRolesScreen`, `loadRole`, `loadActiveRoles`, `loadUserAssignments`, `fetchRolesPage`, and `fetchUserAssignments`.
- Policies: Implemented `canReadRoles`, `canManageRoles`, `canAssignRoles`.
- Components:
  - `<PermissionPicker>`: interactive module-grouped checkbox tree with "Select all" / "Deselect all" toggles and permission descriptions.
  - `<RoleForm>`: Create / Edit role form with code (CodeInput/FixedCode), details, and permission picker.
  - `<RolesTable>` & `<RolesPage>`: cursor-paginated roles list table with code links, permission counts, system role indicators, and status badges.
  - `<RoleDetail>`: comprehensive role detail view with metadata overview, system role lock notice, and granted permissions categorized by module.
  - `<RoleActions>`: archive role confirmation dialog.
  - `<AssignRoleForm>` & `<AssignRoleButton>`: dialog for assigning roles at organization, branch, or warehouse scope with dynamic scope target selectors.
  - `<UserAssignments>` & `<RevokeAssignmentButton>`: user detail assignments card with role links, scope badges, granted date, and revocation confirmation dialogs.
- Routes:
  - `src/app/(app)/[org]/users/roles/page.tsx`
  - `src/app/(app)/[org]/users/roles/new/page.tsx`
  - `src/app/(app)/[org]/users/roles/[id]/page.tsx`
  - `src/app/(app)/[org]/users/roles/[id]/edit/page.tsx`
  - Integrated assignments, active roles, branches, and warehouses into `src/app/(app)/[org]/users/[id]/page.tsx` and `<UserDetail>`.
- Verification: Full check suite (`pnpm check` with 411 tests across 66 test files) and Next.js production build (`pnpm build`) pass cleanly.
