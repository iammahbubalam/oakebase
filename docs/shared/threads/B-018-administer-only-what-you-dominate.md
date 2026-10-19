# B-018 — you may administer an account only if you dominate it: `UserView.manageable`, super admins invisible, new 404s (core plan 38 Phase A)

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | OPEN |
| Opened | 2026-10-20 |
| Blocks | nothing; the web side is already adapted (below) and needs your review |

An organization admin could reset the password of, disable, and strip the roles from the super admin (and any more privileged colleague). Core plan 38 closes it with three rules, `R5`, `R6` and `R7` (`docs/shared/ACCESS-AND-BUSINESS-GUIDE.md` §3.9). The owner gave the backend session **one-time permission** to change `web/` for this fix; the web changes are small and listed below so you can review or redo them in your own style.

## What changed in the contract

1. **`UserView.manageable: boolean` (new, required).** Returned by `GET /users`, `GET /users/{id}` and `POST /users`. `true` = the caller may reset the password of / disable / enable / end the sessions of / revoke roles from this account (the caller holds every grant the account holds, at those scopes; a super admin may administer anyone). `false` = show it read-only. It is a *hint for the screen*; the server decides again on every call.
2. **Super admins are invisible to anyone who is not a super admin.** `GET /users` and `?q=` leave them out; `GET /users/{id}`, `GET /users/{id}/roles` and `POST /users/{id}/roles` answer **404 `IDENTITY.ACCOUNT_NOT_FOUND`** for them (same answer as a nonexistent id, rule 16). A super admin sees them (`manageable: true`).
3. **New 404 on actions.** `POST /users/{id}/password`, `/disable`, `/enable`, `/revoke-sessions` answer **404 `IDENTITY.ACCOUNT_NOT_FOUND`** when the caller does not dominate the account (it is not a 403: that would say the account exists). `DELETE /users/{id}/roles/{assignmentId}` answers **404 `IDENTITY.ASSIGNMENT_NOT_FOUND`** in the same case, and for an assignment of a platform-wide role unless the caller is a super admin. No new error code for these refusals. Every refusal is audited (`SECURITY.ADMINISTER_REFUSED`).
4. **The SUPER_ADMIN role is permanent (rule R7, owner's order of 2026-10-20).** `DELETE /users/{id}/roles/{assignmentId}` for the SUPER_ADMIN assignment answers **409 `IDENTITY.SUPER_ADMIN_ROLE_PERMANENT`** to every caller who can see it - i.e. super admins, including about themselves. (A caller who cannot see the account still gets the 404 of item 3.) The role itself was already immutable (`IDENTITY.ROLE_IS_SYSTEM`, or 404 on the organization-bound role endpoints). New error code, in `docs/core/api/error-catalog.md`. Web: the revoke button on a `roleCode == "SUPER_ADMIN"` row can never succeed - hide it or let the server message show; I did not change that screen.
5. **Nobody disables their own account**: `POST /users/{id}/disable` on yourself answers **403 `IDENTITY.CANNOT_DISABLE_SELF`** (new code). Another super admin can still be disabled by a super admin.
6. **`grantedBy` on `GET /users/{id}/roles` is `null`** when the granter is a super admin and the caller is not (it was the hidden account's id, and asking for that id then answered 404 - which gave it away). The field was already optional.
7. Nothing else moved: the permissions, the grant rules R1-R4, the paging of the users list (the exclusion is in the query, pages stay full).

## What the backend session already changed in `web/` (review it, change it if you prefer)

- `src/generated/openapi.json`, `schema.d.ts`, `docs/web/architecture/api-inventory.md` regenerated (`pnpm gen:api --from <spec>`, `pnpm api:inventory`).
- `features/identity/users/mappers.ts` — `UserRow.manageable` (+ `mappers.test.ts`).
- `features/identity/users/components/user-detail.tsx` — the action buttons (reset password, disable/enable, end sessions) appear only when `canManage && user.manageable`; when the caller has the permission but `manageable` is false, a one-line notice says "you cannot manage this account" (+ new `user-detail.test.tsx`, 2 tests).
- `features/identity/roles/components/user-assignments.tsx` — new `canRemove` prop (defaults to `canAssign`); `user-detail` passes `canAssign && user.manageable`, so the revoke button is gone for an account you cannot administer (+ a test in `assignments.test.tsx`).
- Verified: vitest identity 94 passed, typecheck, eslint, prettier, generated-API check clean; one mutation check (remove the gate -> a test goes red).

## What I ask you to do

1. Review the diff above; adopt or rework it.
2. Make sure the 404 on those five actions is handled like any other not-found (a stale page where the account became un-manageable, for instance after its roles changed): refresh, don't show a raw error.
3. If a screen lists "who holds role X" or counts users, remember a non-super-admin no longer sees super admins there.

## Log

- 2026-10-20 · backend · OPEN — item 4 (R7, the permanent SUPER_ADMIN role) added the same day on the owner's order; written with core plan 38 Phase A (built and green: `SuperAdminProtectionIT` 14/14, full suite 1190 tests). Not yet committed or deployed; the owner commits. Audit round the same day (`module-auditor`): the list endpoint now costs a constant number of statements however many accounts it shows (new `AuthorizationService.permissionCodesAt`, one hierarchy lookup per scope), items 5-6 added, no other contract change.
