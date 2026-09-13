# Plan 04 — organization-bound roles

Status: draft for review · 2026-09-02 · no code written yet

## Why

`identity.role.code` is globally unique across the whole deployment. `RoleService.create` takes an
`organizationId` — used only for the `ROLE_MANAGE` permission check — and never stores it. A role
built inside one organization is, today, assignable inside any other: nothing relates a role to the
organization it was made for.

Confirmed with the human: this is wrong. An account already belongs to exactly one organization
(landed earlier the same day for the identical reason — the cross-organization administration hole).
Roles need the same property.

## The design, and why this shape

Asked whether there's a better way than a quick patch. There is, and it's a well-trodden one: **a
role definition carries the scope it was defined at**, and the rule is *assignable at that scope or
narrower, never broader or elsewhere*. This is exactly how GCP IAM custom roles work (a
project-level custom role is unusable outside that project; an organization-level one works anywhere
under it) and how Kubernetes separates a namespaced `Role` from a `ClusterRole`. Borrowing the shape
rather than inventing one.

Concretely: `identity.role.organization_id` is **nullable**. `NULL` means the role is defined above
any single organization — platform-wide. A value means the role belongs to, and may only be used
within, that organization. `SUPER_ADMIN` is the one row that stays `NULL` — not as a special case
bolted onto the schema, but because "platform-wide" is the honest description of what it already is.

### A correction to this morning's fix

Earlier today (`PrivilegeRules.requireMayAssign`) I closed a live hole — any actor holding
`ROLE_ASSIGN` could grant `SUPER_ADMIN` itself, because it carries zero permission rows and both
existing checks are vacuously true against an empty set. The fix checks `role.isSystemRole()`.

That's coincidentally correct — today the only platform-wide role is also the only seeded one — but
it's asking the wrong question. `system_role` should mean *immutable, seeded, cannot be edited or
archived* (what it protects today via `requireEditable()`), nothing more. Whether a role needs a
super admin to assign it is a question about **scope**, not **provenance**. This plan replaces that
check with `role.isPlatformWide()` (`organizationId == null`). The protection stays continuous
across the change — this generalizes the mechanism, it does not weaken or remove it.

### What this does not build

- No role-template/catalog system (GCP's "predefined roles"). Nothing asks for one; the schema
  doesn't foreclose it later — a future template would just be more `organization_id IS NULL` rows
  with `system_role = false`, no further migration needed.
- No per-organization duplication of `SUPER_ADMIN`. One platform-wide bypass role stays exactly
  that.
- No new `ScopeType`. Branch- or warehouse-level role *definitions* aren't a real need — only
  *assignment* needs that granularity, and it already has it via `ScopeRef`.

## In scope

- `identity.role.organization_id`, nullable, backfilled, then constrained.
- `Role.isPlatformWide()`, `Role.belongsTo(UUID)` on the aggregate.
- `RoleService.create/update/archive/get/listActive` become organization-aware the same way
  `UserService` already is: `requireWithin(organizationId, roleId)`, same `ROLE_NOT_FOUND` for
  "doesn't exist" and "exists, wrong organization" (rule 16).
- `RoleAssignmentService.assign` checks the role's own organization against the assignment's target
  organization (already resolved via `owningOrganization(scope)`, built this morning).
- `PrivilegeRules.requireMayAssign`: `isSystemRole()` → `isPlatformWide()`.

## Out of scope

- Role templates/catalog (see above).
- Anything in `catalog`/`partner` (Phase 2) — this is debt closed before that phase starts, not part
  of it.

## Schema — `V8__organization_bound_roles.sql`

> **Consolidation note.** Written and shipped as its own migration; later folded directly into
> `V4__identity.sql` in a pre-launch schema consolidation (nothing was in production, so there
> was no data to preserve a backfill for). The SQL below is preserved as the original record of
> what was decided and why — it no longer exists as a separate file on disk. See
> `docs/core/PROGRESS.md`'s decision log for the consolidation entry.

```sql
ALTER TABLE identity.role ADD COLUMN organization_id uuid;

-- Backfill: infer from where the role is actually assigned, same approach as the account migration's
-- backfill. A role assigned in only one organization's scope belongs to that organization; one
-- assigned in more than one (should not happen under this design going forward, but nothing
-- stopped it before this migration) gets the lexically-first, deterministically, same trade that migration
-- made and reported the same way.
UPDATE identity.role r
SET organization_id = resolved.organization_id
FROM (SELECT ra.role_id,
             min(CASE ra.scope_type
                     WHEN 'ORGANIZATION' THEN ra.scope_id
                     WHEN 'BRANCH' THEN (SELECT b.organization_id FROM organization.branch b
                                         WHERE b.id = ra.scope_id)
                     WHEN 'WAREHOUSE' THEN (SELECT w.organization_id FROM organization.warehouse w
                                            WHERE w.id = ra.scope_id)
                     END::text)::uuid AS organization_id
      FROM identity.role_assignment ra
      GROUP BY ra.role_id) AS resolved
WHERE r.id = resolved.role_id
  AND r.system_role = false
  AND resolved.organization_id IS NOT NULL;

-- Anything non-system and still unresolved (created but never assigned) goes to the seeded
-- organization, same fallback and same guard-and-fail if it doesn't exist as that migration used.
UPDATE identity.role
SET organization_id = (SELECT id FROM organization.organization ORDER BY created_at LIMIT 1)
WHERE organization_id IS NULL AND system_role = false;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM identity.role WHERE organization_id IS NULL AND NOT system_role) THEN
        RAISE EXCEPTION 'Cannot assign roles to an organization: organization.organization is empty.';
    END IF;
END $$;

-- Platform-wide and seeded coincide exactly, today. If that ever needs to diverge this is a new,
-- deliberate migration — not a constraint loosened preemptively for a need that doesn't exist yet.
ALTER TABLE identity.role
    ADD CONSTRAINT role_organization_matches_system_flag
    CHECK ((organization_id IS NULL) = system_role);

ALTER TABLE identity.role DROP CONSTRAINT role_code_unique;
CREATE UNIQUE INDEX role_code_unique_platform ON identity.role (code) WHERE organization_id IS NULL;
CREATE UNIQUE INDEX role_code_unique_org ON identity.role (organization_id, code)
    WHERE organization_id IS NOT NULL;

CREATE INDEX role_organization_idx ON identity.role (organization_id);
```

No change to `identity.role_assignment` — it already carries the scope; this plan adds a check that
the *role's own* organization agrees with it.

## API surface

No new endpoints, no new request fields. `RoleController` already threads `organizationId` through
every method as a query parameter for the permission check; it now does double duty as the
ownership check too — identical to how `UserController` already works.

`listActive(organizationId)` stops returning platform-wide roles. `SUPER_ADMIN` remains assignable
by a super admin via its well-known seeded id, the same way `BootstrapAdminService` already reaches
it — by `findByCode`, never through this listing.

## Error codes

None new. `IdentityError.ROLE_NOT_FOUND` for out-of-organization and platform-wide-via-org-endpoint
alike (rule 16). `IdentityError.IDENTITY_PERMISSIONS_RESTRICTED` for the assignment guard, unchanged
from this morning's fix — only its condition changes.

## Files, by path

| File | Change |
|---|---|
| `db/migration/V8__organization_bound_roles.sql` (new, later folded into `V4__identity.sql`) | above |
| `identity/internal/domain/Role.java` | `organizationId` field; `create(organizationId, ...)` requires it non-null; `createSystem` leaves it null; `isPlatformWide()`, `belongsTo(UUID)` |
| `identity/internal/domain/PrivilegeRules.java` | `requireMayAssign`: `role.isSystemRole()` → `role.isPlatformWide()`, comment corrected to explain the distinction |
| `identity/internal/service/RoleService.java` | `create` passes `organizationId` into `Role.create`; `update/archive/get` gain `requireWithin`; `listActive` filters by `organization_id` |
| `identity/internal/service/RoleAssignmentService.java` | `assign` checks `role.isPlatformWide() || role.belongsTo(targetOrganization)` against the already-resolved `owningOrganization(scope)` |
| `identity/internal/persistence/RoleRepository.java` | `existsByIdAndOrganizationId`, org-filtered `findByStatusWithPermissions` |

## Tests, and which of the nine they touch

- **Test 6, this module's write path again:** a role created in organization A is refused when
  assignment is attempted in organization B — `ROLE_NOT_FOUND`-shaped where the role is looked up
  cross-org, matching the pattern `CrossOrganizationIT` already established for accounts.
- `SUPER_ADMIN` (platform-wide) remains assignable in any organization by a super admin, and remains
  refused to everyone else — regression on this morning's fix, now via `isPlatformWide()` instead of
  `isSystemRole()`; mutate the new check, confirm the existing `PrivilegeEscalationIT` tests still
  catch it.
- `listActive` for organization A never returns a role belonging to organization B or a
  platform-wide one.
- Uniqueness: same code in two different organizations is allowed; the same code twice in one
  organization is refused; `SUPER_ADMIN`'s code stays globally unique among platform-wide rows.
- Migration backfill, against seeded fixture data mirroring what the account migration's test coverage already
  established for the account case.

## How the human verifies it by hand

```bash
# role created under org A
curl -s -X POST 'http://localhost:8080/api/v1/roles?organizationId='$ORG_A \
  -H "Authorization: Bearer $ADMIN_A_TOKEN" -H 'Content-Type: application/json' \
  -d '{"code":"CASHIER","name":"Cashier","permissions":["ORGANIZATION.READ"]}'

# attempt to assign it inside org B — expect 404 IDENTITY.ROLE_NOT_FOUND
curl -s -X POST "http://localhost:8080/api/v1/users/$SOME_ORG_B_ACCOUNT/roles" \
  -H "Authorization: Bearer $ADMIN_B_TOKEN" -H 'Content-Type: application/json' \
  -d '{"roleId":"<the-CASHIER-id>","scopeType":"ORGANIZATION","scopeId":"'$ORG_B'"}'
```

## Open questions

None blocking. Worth a look later, not now: whether `RoleService.listActive` should offer an
explicit "include platform-wide" flag for a super admin's own UI, versus always reaching
`SUPER_ADMIN` by its known id as today.
