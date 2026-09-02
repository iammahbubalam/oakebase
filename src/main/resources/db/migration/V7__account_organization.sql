-- An account belongs to exactly one organization.
--
-- V5 says the opposite: "No organization_id: scope comes from role assignments, so a user spanning
-- two organizations is two assignments rather than a schema change." That describes a model this
-- business does not want. A person who works for two organizations gets **two accounts**, with
-- separate credentials — which is the stronger arrangement anyway, because it means a compromised
-- password reaches one organization rather than both.
--
-- The reason this is a correctness fix and not a modelling preference:
--
--   POST /api/v1/users/{accountId}/password?organizationId={orgId}
--
-- Both values came from the caller, and nothing related them. The service checked "do you hold
-- USER_MANAGE in orgId" — true, for the caller's own organization — and then applied the change to
-- any accountId in the system. An administrator of organization A could reset the password of
-- organization B's super admin and sign in as them. The permission check was real; it guarded the
-- wrong noun. Rule 12 asks for permission AND scope, and the scope has to be the target's, not one
-- the caller nominates.
--
-- Super admins are unaffected: AuthorizationService short-circuits on superAdmin() before any
-- scope is consulted, so an owner still reaches every organization. The column says where the
-- account lives, not how far its holder can see.

ALTER TABLE identity.account
    ADD COLUMN organization_id uuid;

-- ---------------------------------------------------------------- backfill
--
-- Existing accounts predate the column, so their organization has to be inferred. Role assignments
-- are the only evidence there is, and they are good evidence: an assignment is what put the account
-- inside an organization in the first place.
--
-- This reaches across into the `organization` schema, which module code may never do. A migration
-- is the one place it is legitimate: it runs once, outside the application, and the alternative is
-- a backfill script that has to be remembered and run by hand.

UPDATE identity.account a
SET organization_id = resolved.organization_id
FROM (SELECT ra.account_id,
             -- An account with assignments in more than one organization should not exist under
             -- the new model, but the old model allowed it, so pick deterministically rather than
             -- by scan order. Cast through text because Postgres has no min(uuid) aggregate — the
             -- ordering is arbitrary either way; only its stability matters.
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
      GROUP BY ra.account_id) AS resolved
WHERE a.id = resolved.account_id
  AND resolved.organization_id IS NOT NULL;

-- Anything still unresolved held no assignment at all — a freshly created account, or one whose
-- roles were all revoked. It goes to the seeded organization, which is the only one that exists
-- in a deployment that has not been configured yet.
UPDATE identity.account
SET organization_id = (SELECT id
                       FROM organization.organization
                       ORDER BY created_at
                       LIMIT 1)
WHERE organization_id IS NULL;

-- If that subquery found nothing there is no organization to belong to, and continuing would
-- write NULL into a column about to be NOT NULL. Stop with something a human can act on rather
-- than with a constraint violation naming neither cause nor cure.
DO
$$
    BEGIN
        IF EXISTS (SELECT 1 FROM identity.account WHERE organization_id IS NULL) THEN
            RAISE EXCEPTION
                'Cannot assign accounts to an organization: organization.organization is empty. '
                    'V3 seeds one row (code MAIN); if it was deleted, recreate it before migrating.';
        END IF;
    END
$$;

ALTER TABLE identity.account
    ALTER COLUMN organization_id SET NOT NULL;

-- Read on every administrative check, and it is the column that decides whether a caller may act
-- on a row at all.
CREATE INDEX account_organization_idx ON identity.account (organization_id);

COMMENT ON COLUMN identity.account.organization_id IS
    'The organization this account belongs to. Set at creation from the creating administrator''s '
        'scope, never updated: moving an account between organizations would rewrite who its past '
        'audit entries were attributable to. A person working for two organizations holds two '
        'accounts. Plain uuid, no foreign key — the reference crosses a module boundary (spec §7.1).';

-- Supersedes the V5 comment, which described the model that produced the cross-organization hole.
COMMENT ON TABLE identity.account IS
    'Staff. Each account belongs to exactly one organization (organization_id, immutable). Role '
        'assignments then say what it may do and where inside that organization — an account with '
        'no assignment can sign in and do nothing.';
