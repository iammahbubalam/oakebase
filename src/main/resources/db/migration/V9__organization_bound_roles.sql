-- A role belongs to the organization it was defined for — the same property V7 gave accounts, and
-- for the identical reason: identity.role.code was globally unique, and RoleService.create took an
-- organizationId that was checked for authorization and then never stored. A role built inside one
-- organization was assignable inside any other; nothing related the two.
--
-- The shape borrows from GCP IAM custom roles and Kubernetes' Role vs ClusterRole: a role
-- definition carries the scope it was defined at, and it may be assigned at that scope or narrower,
-- never elsewhere. organization_id NULL means "defined above any single organization" —
-- platform-wide. SUPER_ADMIN is the one row that stays NULL, because that is what it already is,
-- not because it is special-cased.
--
-- Platform-wide and system-seeded coincide exactly today — enforced below by a CHECK. If that ever
-- needs to diverge (a platform-wide role that is not seeded, or a seeded org-scoped template) it is
-- a new, deliberate migration, not a constraint loosened now for a need that does not exist yet.

ALTER TABLE identity.role ADD COLUMN organization_id uuid;

-- ---------------------------------------------------------------- backfill
--
-- Same approach V7 used for accounts: infer the owning organization from where the role is
-- actually assigned. A role assigned within only one organization's scope belongs to that
-- organization. One assigned across more than one — nothing stopped that before this migration —
-- gets the lexically-first, deterministically, the same trade V7 made.

UPDATE identity.role r
SET organization_id = resolved.organization_id
FROM (SELECT ra.role_id,
             min(CASE ra.scope_type
                     WHEN 'ORGANIZATION' THEN ra.scope_id
                     WHEN 'BRANCH' THEN (SELECT b.organization_id
                                         FROM organization.branch b
                                         WHERE b.id = ra.scope_id)
                     WHEN 'WAREHOUSE' THEN (SELECT w.organization_id
                                            FROM organization.warehouse w
                                            WHERE w.id = ra.scope_id)
                     END::text)::uuid AS organization_id
      FROM identity.role_assignment ra
      GROUP BY ra.role_id) AS resolved
WHERE r.id = resolved.role_id
  AND r.system_role = false
  AND resolved.organization_id IS NOT NULL;

-- A non-system role created but never assigned has no evidence to infer from. Goes to the seeded
-- organization, same fallback V7 used.
UPDATE identity.role
SET organization_id = (SELECT id FROM organization.organization ORDER BY created_at LIMIT 1)
WHERE organization_id IS NULL
  AND system_role = false;

-- If that subquery found nothing there is no organization to belong to, and continuing would leave
-- rows the coming NOT-NULL-shaped CHECK will reject with no explanation. Stop with something a
-- human can act on.
DO
$$
    BEGIN
        IF EXISTS (SELECT 1 FROM identity.role WHERE organization_id IS NULL AND NOT system_role) THEN
            RAISE EXCEPTION
                'Cannot assign roles to an organization: organization.organization is empty. '
                    'V3 seeds one row (code MAIN); if it was deleted, recreate it before migrating.';
        END IF;
    END
$$;

-- ---------------------------------------------------------------- constraints

ALTER TABLE identity.role
    ADD CONSTRAINT role_organization_matches_system_flag
    CHECK ((organization_id IS NULL) = system_role);

ALTER TABLE identity.role DROP CONSTRAINT role_code_unique;

-- Two partial indexes replace the one global constraint: a code is unique among platform-wide
-- roles, and separately unique per organization — "CASHIER" in org A and "CASHIER" in org B are
-- different roles that happen to share a name, not a collision.
CREATE UNIQUE INDEX role_code_unique_platform
    ON identity.role (code) WHERE organization_id IS NULL;
CREATE UNIQUE INDEX role_code_unique_org
    ON identity.role (organization_id, code) WHERE organization_id IS NOT NULL;

-- The hot lookup: every RoleService method now filters or validates by organization.
CREATE INDEX role_organization_idx ON identity.role (organization_id);

COMMENT ON COLUMN identity.role.organization_id IS
    'The organization this role was defined for and may be assigned within. NULL means '
        'platform-wide — today, exactly the seeded SUPER_ADMIN row. Plain uuid, no foreign key: '
        'the reference crosses a module boundary (spec §7.1).';
