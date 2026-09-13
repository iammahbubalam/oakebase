-- The SUPER_ADMIN role, and nothing else.
--
-- Deliberately NO bootstrap account here. A seeded account needs a password, and a password in a
-- migration is a password in the repository — readable by anyone who clones it, and permanent,
-- because a migration is never edited once it has run anywhere. Every ERP that ships with
-- admin/admin does so because someone found this convenient.
--
-- The first account is created at startup from BOOTSTRAP_ADMIN_PASSWORD instead, by
-- BootstrapAdminService, which refuses to create one if the variable is absent. Plan 02 slice J.

-- organization_id is left unset, so it stays NULL — platform-wide, per V4's
-- role_organization_matches_system_flag CHECK (organization_id IS NULL) = system_role.
--
-- ON CONFLICT names role_code_unique_platform's own predicate. A bare ON CONFLICT (code) does not
-- resolve: V4 defines two partial unique indexes, one per organization and one for platform-wide
-- roles, and Postgres only matches a partial index as a conflict target when the WHERE clause here
-- repeats its condition exactly.
INSERT INTO identity.role (id, code, name, description, system_role)
VALUES ('01900000-0000-7000-8000-000000000010',
        'SUPER_ADMIN',
        'Super Admin',
        'Total operational control. Bypasses every permission check but not the audit log — the '
            'owner can see what anyone did, and so can an auditor.',
        true)
ON CONFLICT (code) WHERE organization_id IS NULL DO NOTHING;

-- SUPER_ADMIN holds no permission rows on purpose.
--
-- The bypass is an explicit branch in AuthorizationService, not a role listing every permission.
-- A role listing them all would silently miss a new module's permissions until someone remembered
-- to extend it — a privilege *gap* nobody notices, because the owner simply finds they cannot do
-- something and assumes it is a bug. Plan 02 §9.
