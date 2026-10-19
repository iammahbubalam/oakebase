# Plan 38 - security audit of who may administer whom, and protecting the super admin

Status: **Phase A BUILT 2026-10-20 (backend + web; uncommitted until the owner says so). Phase B = plan 39, in the backlog (`docs/core/BACKLOG.md`). Phase C is folded into plan 39 slice B5 (A7/A8) and decision D4 (A9).** Origin: the owner saw that an organization admin can delete the super admin, asked why the super admin's scope is an organization instead of "everything above the organizations", and asked for an audit of permission and scope. This document is the report and the plan.

## 1. Verdict

**The authorization model protects what you may GRANT. It does not protect WHOM you may administer.** The four escalation rules (R1-R4) stop a person from handing out powers they do not hold. Nothing stops a person who holds `IDENTITY.USER_MANAGE` from resetting the password of, disabling, or stripping the roles of an account that holds far more power than they do. The super admin is the worst case because it lives *inside* an organization, but the hole is general.

## 2. Findings (all proved on a real database by `SuperAdminProtectionIT`, written first and red)

Setup used by the test = the production shape: the super admin is an account of the organization, `SUPER_ADMIN` granted at that organization's scope; the organization admin holds every identity permission at the organization (what the Acme Dairy `ORG_ADMIN` role grants).

| # | Severity | Finding | Proof (HTTP answer to the organization admin) |
|---|---|---|---|
| A1 | **CRITICAL** | An organization admin can **reset the super admin's password** and sign in as the super admin: full platform takeover | `POST /users/{superAdmin}/password` -> **204** |
| A2 | **CRITICAL** | An organization admin can **remove the super admin's `SUPER_ADMIN` role assignment** - the owner is permanently stripped of control; recovery needs the database | `DELETE /users/{superAdmin}/roles/{assignment}` -> **204**, row deleted |
| A3 | **HIGH** | An organization admin can **disable** the super admin (lock-out) and **end its sessions** | `POST .../disable` -> **204**; `POST .../revoke-sessions` -> **200** |
| A4 | **HIGH** | The same hole for **any** account: a clerk holding only `USER_MANAGE` took over a more privileged administrator | `POST /users/{orgAdmin}/password` by the clerk -> **204** |
| A5 | MEDIUM | The super admin is **visible** to organization admins (user list, its role assignments) - username and power are disclosed | `GET /users?organizationId=` lists it |
| A6 | MEDIUM (design) | **The super admin has no platform scope.** `account.organization_id` is `NOT NULL`, the only scope types are `ORGANIZATION`/`ORG_UNIT`/`LOCATION`, and the bootstrap puts the owner inside organization `MAIN` with `SUPER_ADMIN` granted at `ORGANIZATION(MAIN)`. The *power* is platform-wide (the bypass reads the role, at any scope) but the *record* sits inside one organization - which is exactly why that organization's admins can reach it (A1-A5) | `V4__identity.sql`; `BootstrapAdminService`; `PrincipalLookup.isGenuineSuperAdmin` |
| A7 | LOW-MEDIUM | An organization admin can **archive their own organization** (`ORGANIZATION.MANAGE`) once its locations and org units are archived | `OrganizationService.archive` |
| A8 | LOW-MEDIUM | **Units of measure and tax codes are global**: any organization's admin can change them for every organization (by design today; a decision) | `UomService` (writes checked at the caller's own organization) |
| A9 | LOW | Usernames are unique across the platform: creating `admin` in another organization answers "taken" - a cross-organization existence oracle | `account_username_unique UNIQUE (username)` |
| A10 | INFO | The test suite proved the grant rules (R1-R4) and the cross-organization rule, not the "administer a more powerful account" rule; the documentation (guide 3.5, plan 02 section 8) says platform-wide roles are "not delegable", which is true for *assigning* and false for *revoking* | `PrivilegeEscalationIT`, `CrossOrganizationIT` |

## 3. Root causes

1. **No target check.** `UserService.changePassword/disable/enable/revokeSessions` and `RoleAssignmentService.revoke` check the actor's permission and that the account is in the named organization (`requireWithin`) - never *who the target is*.
2. **Revoke has no R4.** `RoleAssignmentService.revoke` asks only `has(ROLE_ASSIGN, assignment.scope())`. The super admin's assignment is scoped to the organization, so the organization's admin passes.
3. **The owner is a member of an organization** (A6).

## 4. What was checked and holds (so the report is not only bad news)

An organization admin **cannot**: read the audit log, create an organization, grant `SUPER_ADMIN` (R4 on assign), grant themselves a role (R3), create or edit a role beyond their own permissions (R2), or see another organization's records (404, rule 16: proved by `CrossOrganizationIT`, `OrganizationBoundRolesIT`, and live on production, where the new admin's organization list shows only Acme Dairy). `SUPER_ADMIN` itself is immutable and only the seeded system role counts as the bypass (`isGenuineSuperAdmin` checks system flag, platform-wide, active, and code).

## 5. Exposure on production today

`org.admin` (the organization admin created on 2026-10-20) holds `IDENTITY.USER_MANAGE`, `ROLE_ASSIGN` and `SESSION_REVOKE` at the Acme Dairy organization, and the super admin `admin` belongs to that same organization (the renamed `MAIN`). So **A1-A3 are exploitable on production by that account right now.** Interim options, none needing code:

- **I1 (recommended): re-home the super admin into a new `PLATFORM` organization** (create the organization through the API, then move the `admin` account and its assignment to it in the database). The Acme Dairy admin can no longer reach the account: it is "another organization's account" (404). Keeps the organization admin's staff-management powers. Reversible.
- **I2:** remove `USER_MANAGE`, `ROLE_ASSIGN`, `SESSION_REVOKE` from the `ORG_ADMIN` role until Phase A ships. Closes A1-A4 at once but the organization admin cannot manage staff.

I1 does **not** close A4 (a clerk with `USER_MANAGE` over a more privileged admin of the same organization); only Phase A does.

## 6. Design

### Phase A - administer only what you dominate (backend only, no schema; the urgent fix)

- **R5, "you may administer an account only if you dominate it":** new `PrivilegeRules.requireMayAdminister(...)`. The target's *effective grants* (computed from its role assignments **regardless of whether the account is active** - a disabled or locked account must not become a back door, because `PrincipalLookup.resolve` returns nothing for them) must each be held by the actor at that scope; a target that holds `SUPER_ADMIN` requires a super admin actor. Failure answers `IDENTITY.ACCOUNT_NOT_FOUND` / 404 (rule 16, never reveals that a super admin exists). Applied to: reset password, disable, enable, revoke sessions, and revoking any of the target's assignments. Equal-privilege peers may administer each other (decision D6).
- **R4 for revoke:** revoking an assignment of a platform-wide role needs a super admin.
- **R6, super admins are invisible to non-super-admins:** excluded from `GET /users` and `/users?q=`, and `GET /users/{id}`, `GET /users/{id}/roles` answer 404 for them (A5).
- Error codes: none new (404 reuses `IDENTITY.ACCOUNT_NOT_FOUND`, `IDENTITY.ASSIGNMENT_NOT_FOUND`). Web impact: an organization admin's user list no longer contains the super admin; the buttons for accounts they cannot administer should not be offered (the 404 is handled like any not-found). Thread to the frontend when built.
- Tests: `SuperAdminProtectionIT` (already written: 7 tests, 5 red + the clerk case; 2 controls green), plus unit tests of R5 (dominance, equal peers, disabled target, super admin target), a test that a **disabled** super admin cannot be re-enabled by an organization admin, and mutation checks (delete each rule -> red).

### Phase B - give the super admin a home above the organizations (the model fix, schema + web) - moved to plan 39

Written out in full, with the slices, the two-release rollout and the owner's hand-verification, in **`docs/core/plans/39-platform-scope.md`**, and listed in `docs/core/BACKLOG.md`. In one line: a `PLATFORM` scope containing every organization; the super admin becomes an account with no organization holding `SUPER_ADMIN` at `PLATFORM`; migrations `V20`-`V22`; shipped as *expand* then *move*. Parked by the owner on 2026-10-20 because Phase A already makes the current shape safe.

### Phase C - decisions about powers, not bugs (now plan 39 slice B5 and D2-D4)

Whether archiving an organization and editing the global units and tax codes should be super-admin-only (A7, A8); whether usernames should be unique per organization (A9, changes sign-in: username alone would no longer identify the account).

## 7. Files (Phase A, as built)

Backend, all under `core/src/main/java/com/oakebase/identity/internal/`: new `domain/AccountPrivileges.java`, `service/AccountAccess.java`; changed `domain/PrivilegeRules.java` (R5 `mayAdminister`, R6 `mayDiscover`), `service/PrincipalLookup.java` (`privilegesOf`), `service/UserService.java` (target check on reset-password / disable / enable / revoke-sessions; `list`/`get` return `Entry(account, manageable)`), `service/RoleAssignmentService.java` (discover check on assign / list; revoke: platform-wide role needs a super admin, and R5), `persistence/AccountRepository.java` (listing hides super admins unless the caller is one), `persistence/RoleAssignmentRepository.java`, `web/UserController.java`, `web/view/UserView.java` (`manageable`). Tests: new `identity/SuperAdminProtectionIT.java` (14 tests), `CrossOrganizationIT` adapted. Frontend: `generated/openapi.json` + `schema.d.ts`, `features/identity/users/mappers.ts` (+test), `users/components/user-detail.tsx` (+new test), `roles/components/user-assignments.tsx` (+test), `docs/web/architecture/api-inventory.md`. No schema change, no new error code (404 reuses `IDENTITY.ACCOUNT_NOT_FOUND` / `IDENTITY.ASSIGNMENT_NOT_FOUND`); a refusal is audited as `SECURITY.ADMINISTER_REFUSED`.

Verified 2026-10-20: `SuperAdminProtectionIT` 14/14; five mutation checks (remove each rule -> red); full backend `./mvnw clean verify` 1190 tests, 0 failures; web identity tests 94 passed, typecheck / eslint / prettier / generated-API checks clean.

### R7 - the SUPER_ADMIN role is permanent (added 2026-10-20 on the owner's order)

"The super admin role must be non-deletable. Even a super admin cannot delete his own roles." Built: `RoleAssignmentService.revoke` refuses to withdraw the SUPER_ADMIN assignment from **anyone** - another super admin, or himself - with `409 IDENTITY.SUPER_ADMIN_ROLE_PERMANENT` (new code, audited as `SECURITY.SUPER_ADMIN_REVOKE_REFUSED`); asked after the 404 gates so a stranger still learns nothing. The role itself was already immutable (`Role.requireEditable` -> `IDENTITY.ROLE_IS_SYSTEM`). Test: `SuperAdminPermanenceIT`. **Decided:** only the SUPER_ADMIN assignment is permanent - a super admin may still withdraw any *other* role (from himself or others), because the bypass makes them irrelevant to his power. **Consequence:** a super admin can be demoted only by a deliberate database operation (that is the point), or neutralised by *disabling* the account (R5 lets a super admin do that to another). **Not decided, flagged:** the same lock-out can still happen through `disable` - nothing stops the last super admin disabling his own account.

### Audit of Phase A (2026-10-20, `module-auditor`, sonnet) - what held, what did not

Verdict: **no route found** by which a caller who is not a super admin can reset, disable, end the sessions of, strip a role from or read a super admin, or an account whose grants they do not fully hold (every endpoint that takes an account id was probed; no other module reads `identity`; rule-16 answers are identical for a ghost id, a hidden super admin and a non-dominated administrator). Findings, each verified before acting:

| # | Finding | Verdict | Resolution |
|---|---|---|---|
| 1 | `GET /users` cost accounts x grants statements (26 for 4 accounts, 406 for 42): `hasCode` resolves the scope's ancestors on every miss | **held (HIGH)** | New `AuthorizationService.permissionCodesAt(scope)` = one hierarchy lookup per scope; the rule takes a memoised `heldAt` function, shared by a page; a super admin actor skips the lookup; `get` is one lookup (`manageableOrNotFound`). `AdministerRulesIT.listCost...` (3 vs 30 accounts), mutation-proved |
| 2 | Org admin's attack on the owner's *role assignment* was the one refusal not audited (a redundant `platformWide &&` clause short-circuited); the R6 404s on a change were not audited either | **held (MEDIUM)** | The audit now happens first (`mayAdminister`); granting a role to a hidden super admin is audited (`requireDiscoverableForChange`); reads stay unaudited on purpose (every unknown id would append to an append-only table). `everyRefusedChangeIsAudited` covers all six changes |
| 3 | A super admin could disable himself (the only one: platform locked out, token 401, only SQL recovers) - defeats R7's goal | **held (MEDIUM)** | `IDENTITY.CANNOT_DISABLE_SELF` (403) for everyone; disabling *another* super admin stays allowed (the way a compromised owner is neutralised). **Residual:** two super admins disabling each other at the same instant; needs two people racing |
| 4 | `grantedBy` named the hidden super admin and `GET /users/{id}` then 404 confirmed it | **held (MEDIUM)** | `grantedBy` is null for a non-super-admin caller when the granter is a super admin. **Residual, not fixed:** `createdBy`/`recorded by` on documents of other modules, and `POST /users` answering `USERNAME_TAKEN` (plan 39 D4 / A9) still betray an existing super admin to someone who already holds its id or name |
| 5 | R5 means an administrator cannot administer an account holding a permission they lack (a cashier with one ACCOUNTING grant, administered by an identity-only admin: 404) | **held, by design - stated now** | Documented in the guide: keep the organization admin's role a superset of the organization's roles (a role a non-super-admin creates always is, by R2). `org.admin` holds 52 permissions org-wide, not only identity ones - the earlier text above understated it - so this affects only roles a super admin gave beyond that |
| 6 | Tests green when the rule is broken (403 instead of 404; `?q=` search; positive revoke; hierarchy; no unit tests of R5) | **held (MEDIUM)** | `assertRefused` now demands 404 + the not-found code; search, success paths, hierarchy, audit-per-action, archived role, granter, cost tests added; `AdministerRuleTest` (R5/R6 units). 7 mutations, all caught |
| 7 | `privilegesOf` marked super admins with the status-dependent test while the SQL hide was status-blind | **held (latent)** | Status-blind in both (`isSuperAdminRole`); untrue comments corrected |
| 8 | A hidden super admin costs 6 statements, a nonexistent id 4 (median 5.0 vs 3.3 ms in-process); a refused call commits an audit row, unbounded by any rate limit | **held (LOW), accepted** | Status, code and message are identical; the timing needs the target id (finding 4 was the source, now closed) and a network adds more jitter than 1.7 ms. Audit growth is the pattern `PERMISSION_DENIED` already has: `BACKLOG.md` |
| 9 | Stale comments ("newest first", "platform-wide role is withdrawn only by a super admin") | held (LOW) | Corrected |

Also found by the new tests, not by the auditor: `Set.of().contains(null)` threw in the first version of finding 4's fix whenever a super admin listed an assignment with no granter (every bootstrap assignment) - fixed before it left the working tree.

## 8. Decisions (resolved 2026-10-20)

1. **Phase A now?** Yes - built.
2. **Hide super admins from organization admins (R6)?** Yes - built.
3. **Interim on production: I1 (re-home the super admin)?** **Not run, not authorized.** Phase A makes it unnecessary once it is committed, pushed and deployed; until then `org.admin` can still reach the super admin account (A1-A3).
4. **Phase B (the `PLATFORM` scope)?** Yes, but later: plan 39, listed in `docs/core/BACKLOG.md`.
5. **Archive an organization / edit global units and tax codes: super admin only?** Carried into plan 39 (D2, D3, slice B5).
6. **May two equal-privilege administrators administer each other?** Yes (built as such: equal peers are allowed, collusion between equals is the accepted, audited residual).
