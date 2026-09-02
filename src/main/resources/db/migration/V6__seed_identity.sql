-- The SUPER_ADMIN role, and nothing else.
--
-- Deliberately NO bootstrap account here. A seeded account needs a password, and a password in a
-- migration is a password in the repository — readable by anyone who clones it, and permanent,
-- because a migration is never edited once it has run anywhere. Every ERP that ships with
-- admin/admin does so because someone found this convenient.
--
-- The first account is created at startup from BOOTSTRAP_ADMIN_PASSWORD instead, by
-- BootstrapAdminService, which refuses to create one if the variable is absent. Plan 02 slice J.

INSERT INTO identity.role (id, code, name, description, system_role)
VALUES ('01900000-0000-7000-8000-000000000010',
        'SUPER_ADMIN',
        'Super Admin',
        'Total operational control. Bypasses every permission check but not the audit log — the '
            'owner can see what anyone did, and so can an auditor.',
        true)
ON CONFLICT (code) DO NOTHING;

-- SUPER_ADMIN holds no permission rows on purpose.
--
-- The bypass is an explicit branch in AuthorizationService, not a role listing every permission.
-- A role listing them all would silently miss a new module's permissions until someone remembered
-- to extend it — a privilege *gap* nobody notices, because the owner simply finds they cannot do
-- something and assumes it is a bug. Plan 02 §9.

COMMENT ON TABLE identity.role IS
    'system_role = true means assignable but never editable, archivable or deletable. '
        'Without it SUPER_ADMIN is one careless UPDATE away from harmless.';
