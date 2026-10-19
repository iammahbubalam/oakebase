# Plan 39 - a PLATFORM scope: the super admin sits above the organizations ("Plan B")

Status: **BACKLOG - drafted 2026-10-20, not approved, no code written.** Owner decision (2026-10-20): build Phase A of plan 38 first (done), park this model fix, return to it later. Origin: plan 38 finding **A6**. Resume by reading plan 38 section 2 first, then this file; the first action on resume is slice B0 (re-verify the facts in section 3 against the then-current code) and a fresh owner approval - nothing here is a licence to start.

## 1. Goal

Make the **model** say what the owner said: *"the super admin sits on top of the organizations; he is the manager of multiple organizations."* Today the super admin's **power** is platform-wide but its **record** is not: it is an account that belongs to one organization, with `SUPER_ADMIN` granted at that organization's scope. Phase A of plan 38 made that safe to live with (no one below a super admin can touch it or see it). This plan removes the cause, so the safety no longer rests on rules R5/R6 alone.

After this plan: a super admin is a **platform account** - it belongs to no organization - holding `SUPER_ADMIN` at a new **`PLATFORM` scope** that contains every organization. Renaming, archiving or re-homing an organization can never touch it.

## 2. Why it was parked, and what protects production in the meantime

Plan 38 Phase A (shipped 2026-10-20) closes every escalation the audit proved (A1-A5, A10): an administrator can act only on accounts they dominate, and super admins are invisible to everyone else. What remains until this plan is **model clarity and blast-radius hygiene**, not an open exploit:

- the super admin lives inside organization `Acme Dairy` (the renamed seed `MAIN`); an organization-level mistake (archive, rename, a bulk operation keyed on the organization) reaches it;
- a super admin looks like staff of one organization in every query keyed on `account.organization_id`;
- the guide has to explain "super admin, but a member of an organization" as a special case.

None of that needs a schema change to stay safe. That is why it is deferred, and why the owner may take it when convenient.

## 3. Facts this plan stands on (verified 2026-10-20; **re-verify in slice B0**)

| Fact | Where |
|---|---|
| `account.organization_id` is `NOT NULL`, set once at creation, never updated; usernames are unique platform-wide | `V4__identity.sql` (`account_username_unique`) |
| `role_assignment.scope_type` is `CHECK IN ('ORGANIZATION','ORG_UNIT','LOCATION')`; `scope_id` is a plain `uuid NOT NULL` | `V4__identity.sql` |
| `ScopeType` has exactly three constants; `ScopeRef` has one factory each | `platform/api/security/ScopeType.java`, `ScopeRef.java` |
| The super-admin bypass is derived from the **role**, not the scope: `PrincipalLookup.isGenuineSuperAdmin` = `system_role` + platform-wide (`organization_id IS NULL`) + `ACTIVE` + code `SUPER_ADMIN`, at **any** scope | `identity/internal/service/PrincipalLookup.java` |
| Scope nesting is answered by `ScopeHierarchy` implementations, collected by `AuthorizationServiceImpl` and dispatched on `handles()`; a scope type nobody handles has no ancestors (deny by default) | `platform/api/security/ScopeHierarchy.java`, `OrganizationScopeHierarchy.java` (handles ORGANIZATION, ORG_UNIT, LOCATION) |
| Only `identity` reads an account's organization: `UserService.ownOrganizationId` (feeds `/me`), `UserService.requireWithin`, and `AccountRepository` queries keyed on `organization_id`. `MeController` already maps "no organization" to `organization: null` | grep of `getOrganizationId()` / `organization_id` |
| `platform.audit_log` has **no** organization column - audit entries need no change | `V1__baseline.sql` |
| The access token carries `sub`, `typ`, realm, session id - **no organization claim** | `RsaTokenIssuer` |
| The web app routes by organization (`/[org]/...`) and lists the organizations the caller may work in from `GET /organizations`, merged with `/me`'s own organization; so a caller with no home organization is structurally possible, but this has **never been exercised** | `web/src/data/session/resolve-organization.ts` |
| Applied migrations are frozen; the last is `V19`; every change is a new file, additive first, one concern per file | `CLAUDE.md`, `MigrationFreezeTest` |

## 4. Scope

**In:** the `PLATFORM` scope type and its hierarchy; account without organization = platform account; moving the production super admin onto it; bootstrap creating a platform account; `/me`, role-assignment and web consequences; the two Phase C power decisions that are cheap once the scope exists (D2, D3 below); docs; tests; a safe two-release rollout.

**Out:** per-organization usernames (D4 recommends against); platform roles other than `SUPER_ADMIN` (a "platform auditor"); more than one platform (this is a single-tenant deployment: exactly one platform, fixed id); any change to how ordinary staff are scoped; multi-currency, reporting, anything on the deferred list.

## 5. Design

### 5.1 The scope

- `ScopeType.PLATFORM`. One fixed scope id: the nil UUID `00000000-0000-0000-0000-000000000000` (`ScopeRef.platform()`), because there is exactly one platform and a scope needs an id. It is a constant, never generated (the "never hand-roll a UUID" rule is about keys of rows; this is a sentinel, named and documented as one).
- **Hierarchy.** `PLATFORM` contains every `ORGANIZATION`. `OrganizationScopeHierarchy` returns `PLATFORM` as the widest ancestor of an organization (and therefore of everything below it). `PLATFORM` itself has no ancestors. Deny by default is preserved: a `PLATFORM` grant covers an organization only because the hierarchy says so, and a grant at an organization never covers `PLATFORM`.
- The super-admin bypass stays role-derived, with one tightening: `isGenuineSuperAdmin` additionally requires the assignment to be **at `PLATFORM`**. A stray `SUPER_ADMIN` row at an organization no longer grants the bypass (it would be refused at creation and by a CHECK anyway; this is belt and braces, in the spirit of the existing `isGenuineSuperAdmin` comment).

### 5.2 The account

- `identity.account.organization_id` becomes **nullable**. `NULL` means *platform account*.
- Invariants (aggregate + service; the cross-table half is a service rule with an IT, because a `CHECK` cannot span tables):
  1. A platform account holds **only** `PLATFORM` assignments, and only of **system roles** (`role.organization_id IS NULL`) - today that is `SUPER_ADMIN` only.
  2. A `PLATFORM` assignment can be held **only** by a platform account.
  3. `SUPER_ADMIN` can be assigned **only at `PLATFORM`** (tightens R4).
  4. The SUPER_ADMIN assignment is **permanent** (plan 38 R7, `IDENTITY.SUPER_ADMIN_ROLE_PERMANENT`): the release-2 data move and its reverse SQL `UPDATE` the assignment's scope in place and never delete and re-insert it; the platform-admin endpoints inherit the rule.
  5. `organization_id` stays immutable: an account never moves between "organization" and "platform" through the API (re-homing is a data migration, not an operation).
- Only a super admin may create a platform account (`POST /api/v1/platform/admins`, new; or an extension of `POST /users` with `organizationId` absent - decided in B2, default: a separate endpoint so the organization-scoped create path can never produce one by omission).
- `Account.create` takes `@Nullable UUID organizationId` through a second factory, `Account.createPlatform(...)`, so a missing organization on the normal factory remains a bug, not a way to create a platform account.

### 5.3 The consequences, by existing code

| Code | Change |
|---|---|
| `UserService.requireWithin(orgId, accountId)` | unchanged and correct: a platform account is in no organization, so every organization-keyed endpoint answers 404 for it - **independent of R5/R6**. This is the structural protection the plan buys. |
| `UserService.ownOrganizationId` | returns empty for a platform account (already `Optional`); `/me` already returns `organization: null`. |
| `AccountRepository.page/search` | rows with `organization_id NULL` never match `organization_id = :id`; the R6 `NOT EXISTS` clause becomes defence in depth (keep it - it also covers a super admin who is, by data error, still inside an organization). |
| `PrincipalLookup` | `superAdmin` requires the `PLATFORM` assignment; `privilegesOf` unchanged. |
| `RoleAssignmentService.assign` | new refusals: `PLATFORM` scope for a non-super-admin actor; non-system role at `PLATFORM`; `SUPER_ADMIN` at a non-`PLATFORM` scope; organization-scope roles to a platform account. Existing error codes where they fit, otherwise one new `IDENTITY.*` code (decided in B2). |
| `RoleAssignmentService.names` | resolves `PLATFORM` to a fixed label, not a lookup. |
| `StructureVisibility` and every other `isOfType(...)` filter | audited in B0 and given a `PLATFORM` test each; deny-by-default must hold for any scope a filter does not know. |
| `BootstrapAdminService` | creates the owner as a **platform account** with `SUPER_ADMIN` at `PLATFORM`; the seed organization (`MAIN`) is created by the organization module as today and the owner is *not* a member of it. |
| `OpenAPI` / web | `ScopeType` gains `PLATFORM` (regenerate `schema.d.ts`, `api-inventory.md`); see 5.5. |

### 5.4 Schema (forward-only; one concern per file; additive first)

```
V20__platform_scope_type.sql         -- widen the CHECK; nothing else
  ALTER TABLE identity.role_assignment DROP CONSTRAINT role_assignment_scope_type_valid;
  ALTER TABLE identity.role_assignment ADD CONSTRAINT role_assignment_scope_type_valid
      CHECK (scope_type IN ('PLATFORM','ORGANIZATION','ORG_UNIT','LOCATION'));
  ALTER TABLE identity.role_assignment ADD CONSTRAINT role_assignment_platform_scope_id
      CHECK ((scope_type = 'PLATFORM') = (scope_id = '00000000-0000-0000-0000-000000000000'));

V21__account_organization_nullable.sql   -- DROP NOT NULL; nothing else
  ALTER TABLE identity.account ALTER COLUMN organization_id DROP NOT NULL;
  COMMENT ON COLUMN identity.account.organization_id IS
      'NULL = a platform account (holds PLATFORM scope only). Immutable after creation.';

V22__move_super_admin_to_platform.sql    -- the data move (release 2 only, see 6)
  -- for each account that holds the genuine SUPER_ADMIN role:
  --   UPDATE identity.role_assignment SET scope_type='PLATFORM', scope_id='0000...0000'
  --       WHERE role_id = (SELECT id FROM identity.role WHERE system_role AND code='SUPER_ADMIN') ;
  --   UPDATE identity.account SET organization_id = NULL WHERE id IN (those accounts);
  -- then add the closing constraint (it is only valid after the move):
  --   a partial unique/CHECK is not possible across tables; the invariant stays a service rule + IT.
```

`MigrationFreezeTest` gains the three hashes (done by the test's own mechanism, not by editing history). `role_assignment_unique` already includes `scope_type, scope_id`, so a platform assignment is unique per account and role.

### 5.5 API and web

- `GET /me`: `organization` is `null` for a platform account (already supported); `grants` empty, `superAdmin` true (unchanged). Document in the guide that a super admin has no home organization.
- `GET /organizations` already returns every organization to a super admin (bypass); the web already offers "every organization the caller may work in".
- The role-assignment dialog offers `PLATFORM` only to a super admin, only for system roles, and without a scope picker (there is one). Today's dialog (`assign-role-dialog.client.tsx`) builds its scope list from `ScopeType` - it must not offer `PLATFORM` to anyone else.
- A small **platform admins** page (super admin only): list, create, disable. Optional in the first release; default: API only, page later. Decide in B3.
- Frontend work follows the repo rule: backend opens a `CONTRACT` thread (`B-0NN`, next free id at that time) before the session ends; the web session owns `web/`. The owner granted cross-over for Phase A only; **this plan assumes the normal split**.
- Things the web must be proven against (first time a user has no home organization): sign-in landing, the organization switcher, `recorded-by` and any component reading `session.organization`. One Playwright flow (sign in as a platform admin; pick Acme Dairy; open Users; the platform account itself is not in the list).

### 5.6 Decisions the owner confirms at approval (defaults in bold)

- **D1 - Platform roles other than `SUPER_ADMIN`?** **No.** `PLATFORM` is for `SUPER_ADMIN` only; a future "platform auditor" is a new plan.
- **D2 - Archiving an organization is super-admin only?** **Yes.** Today archive shares the organization *manage* check (`OrganizationService.requireManage`), so anyone who can edit the organization can retire it. It needs its own permission that only a `PLATFORM` grant can carry (the name is decided in B5; only the system `SUPER_ADMIN` role holds it, enforced by the "system role only at `PLATFORM`" rule). Closes plan 38 A7. An organization admin can no longer archive their own organization.
- **D3 - Global units of measure and tax codes: writes super-admin only?** **Yes** (they are shared by every organization; today any organization's admin can edit them for all - A8). Organization admins keep read. If the business later wants per-organization units, that is its own plan.
- **D4 - Per-organization usernames (A9)?** **No - keep platform-wide uniqueness.** The deployment is one business; the "this username exists elsewhere" oracle reveals nothing a staff member of the same business could not learn, and per-organization usernames would change sign-in (a username would no longer identify an account). Record as an accepted residual in the guide.
- **D5 - May a platform account also hold organization roles?** **No** (invariant 1). A super admin already acts in every organization through the bypass; a mixed account would reintroduce the exact ambiguity this plan removes.

## 6. Rollout: two releases (expand, then move) - because migrations cannot be rolled back

The pipeline rolls the **application** back by image digest; a migration is forward-only. If one release both widened the schema and moved the super admin, rolling the application back would leave an old-shaped app facing a platform account it cannot load (the old `Account` requires an organization). So:

1. **Release 1 - expand (no data moves).** V20 + V21 + all code that tolerates a platform account and a `PLATFORM` scope, behind no flag: with no platform account in the database nothing changes for anyone. Roll back freely. Verify on production: sign in, `/me` unchanged, nothing else different.
2. **Release 2 - move.** V22 (the data move) + bootstrap change + the `isGenuineSuperAdmin` tightening. Before it: `deploy/backup.sh` (the release script already does this) **and** a written reverse SQL kept in the runbook (set `organization_id` back to the organization the backup names; assignment back to `ORGANIZATION`). The tightening of the bypass is the one non-reversible-by-rollback step: after V22 the old image would not recognise the super admin at `PLATFORM`. Therefore **release 2's rollback = restore from the backup taken seconds before** - rehearsed on a scratch database from a copy of production data (`restore-check.sh`) before the real run.

Between the releases the owner signs in as `admin` on production and confirms release 1 is quiet.

## 7. Slices (each ends with "what changed / how to verify by hand / what is next", then waits)

| Slice | Content | Test focus |
|---|---|---|
| **B0 - re-verify** | Re-run the greps in section 3; list every `ScopeType` switch / `isOfType` filter; confirm the web consumers of `ScopeType` and `session.organization`; update this plan if anything moved. No code. | - |
| **B1 - expand** | V20, V21; `ScopeType.PLATFORM`, `ScopeRef.platform()`; hierarchy; `Account.createPlatform`; `PrincipalLookup` tightening **prepared but not yet enforced** (feature-complete behind the data: no platform account exists yet). | migration test on a populated DB (migrate to V19, seed old shape with raw SQL, migrate to V21, old data intact); hierarchy tests; `MigrationFreezeTest`. |
| **B2 - platform accounts** | Create endpoint, assignment rules (5.2), `/me`, bootstrap creates a platform account, new error codes + catalogs, guide updates. | `SuperAdminProtectionIT` extended with the platform shape (the org admin gets 404 with R5/R6 **removed** - the structural proof); rule tests; mutation checks for each new refusal. |
| **B3 - web** | Regenerate API types, assignment dialog, no-home-organization flows, optional platform-admins page, Playwright flow; board thread. | vitest + the one e2e flow; mutation check on the dialog gate. |
| **B4 - move production** | V22 + bootstrap flip + bypass tightening; rehearsal on a restored copy; runbook; the real run. | migration test (old super admin -> platform), `restore-check.sh` drill, hand verification below. |
| **B5 - powers** | D2 (a new archive permission, `PLATFORM` only) and D3 (global master data writes). Independent of B4; may ship earlier. | negative tests: org admin refused (404/403 by rule 16 semantics), super admin allowed. |

Order is B0, B1, B2, B3, B4; B5 any time after B2. Size: backend about 1.5-2 days, web 0.5-1 day, rollout half a day including the rehearsal.

## 8. Files (expected; B0 corrects this list)

New: `V20`, `V21`, `V22` migrations; `identity/internal/service/PlatformAdminService.java` (or an extension of `UserService`); `identity/internal/web/PlatformAdminController.java` (+ views, request records); tests `PlatformScopeIT`, `PlatformAccountIT`, `PlatformMigrationIT`; `docs/shared/threads/B-0NN-platform-scope.md`; runbook entry in `deploy/README.md` (or the ops doc by then) for the release-2 reverse SQL.
Changed: `platform/api/security/ScopeType.java`, `ScopeRef.java`; `organization/internal/security/OrganizationScopeHierarchy.java`; `identity/internal/domain/Account.java`, `PrivilegeRules.java`; `identity/internal/service/PrincipalLookup.java`, `RoleAssignmentService.java`, `UserService.java`, `BootstrapAdminService.java`; `identity/internal/persistence/AccountRepository.java`; `SuperAdminProtectionIT.java`, `TestIdentities.java`; `docs/shared/ACCESS-AND-BUSINESS-GUIDE.md` (3.5 and the rules table), `docs/core/architecture` references to "super admin belongs to an organization", `docs/core/PROGRESS.md`; web: `schema.d.ts`/`openapi.json`, `roles/components/assign-role-dialog.client.tsx`, `roles/mappers.ts`, `roles/schemas.ts`, `domain/access.ts`, `data/session/*`.

## 9. Tests and the ten

Touches **#6** (authorization negative: the platform account is unreachable by direct id from every organization, with and without R5/R6), **#5** (idempotency: platform-account create replays), **#7** unchanged. New proofs: hierarchy (a `PLATFORM` grant covers an organization's location; an organization grant never covers `PLATFORM`; an unknown scope type still denies); a `SUPER_ADMIN` row at `ORGANIZATION` does **not** confer the bypass after B4; a non-system role at `PLATFORM` is refused; the migration moves an old-shape super admin and loses no assignment; the closing mutation set - delete each new refusal, expect a red test.

## 10. How the owner verifies by hand (release 2 on production)

1. `ssh prod`, take the backup (the release does), note the super admin's id: `SELECT id, username, organization_id FROM identity.account WHERE username='admin';` -> a Acme Dairy id before.
2. After the release: same query -> `organization_id` is `NULL`; `SELECT scope_type, scope_id FROM identity.role_assignment WHERE account_id = '<id>';` -> `PLATFORM`, `000...0`.
3. Sign in as `admin`: the organizations list shows Acme Dairy (and any other); `GET /me` -> `"organization": null, "superAdmin": true`.
4. Sign in as `org.admin`: `GET /users?organizationId=<Acme Dairy>` does not contain `admin`; `GET /users/<admin id>` -> 404 `IDENTITY.ACCOUNT_NOT_FOUND`; `POST /users/<admin id>/password` -> 404. (Protected twice now: by the structure and by R5/R6.)
5. `org.admin` tries `POST /organizations/<Acme Dairy>/archive` -> refused (D2).

## 11. Risks and how the plan answers them

| Risk | Answer |
|---|---|
| Rolling back after the data move strands the old image | Two releases; release 2 rollback = restore of the pre-release backup, rehearsed first (section 6). |
| The web assumes every user has a home organization | B0 inventories it; B3 proves it with the one Playwright flow; release 1 changes no behaviour, so a gap cannot reach production before it is tested. |
| A scope filter somewhere treats an unknown scope as "everything" | B0 lists every `isOfType`/switch; each gets a `PLATFORM` test; deny-by-default is already the engine's rule and is asserted again. |
| Two ways to be "super admin" during the transition | Release 1 keeps the old rule; release 2 flips it in one commit with the data; there is never a day where both are valid in production. |
| The nil-UUID sentinel is mistaken for data | Named constant, a `CHECK` that ties `PLATFORM` to it, and a javadoc line; `ScopeRef.platform()` is the only constructor. |
| The only super admin is locked out by a mistake in the move | Rehearsal on a restored copy first; backup immediately before; reverse SQL written and tested; owner holds database access via `ssh prod`. |
| Equal-peer super admins | Unchanged from plan 38 D6: accepted, audited. |

## 12. Open questions for the owner at approval

1. Confirm D1-D5 (defaults above) - or change any.
2. Platform-admins **page** in the first web release, or API only until a second super admin is actually needed? (Default: API only.)
3. After B4, should an `ORGANIZATION`-scoped `SUPER_ADMIN` assignment be made impossible by a database `CHECK` (needs a trigger because it spans tables) or stay a service rule with a test? (Default: service rule + IT; a trigger is one more thing to keep honest.)
