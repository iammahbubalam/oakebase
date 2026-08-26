-- Bootstrap: the first organization.
--
-- Solves a circular dependency that appears the moment `identity` lands (plan 02):
--
--     creating an organization needs a permission
--       -> a permission needs a role assignment
--         -> a role assignment needs a scope
--           -> a scope points at an organization that does not exist yet
--
-- Every ERP breaks this loop by seeding. A migration is the least bad way: it runs exactly once
-- by construction, is versioned alongside the schema, and leaves a record in
-- flyway_schema_history. The alternatives are worse — a first-run bootstrap endpoint has to be
-- secured and can be re-triggered, and a CLI command is another entry point to maintain.
--
-- Plan 02 extends this file's successor with an initial SUPER_ADMIN user scoped to this row.
--
-- The id is fixed rather than generated so that seeds, fixtures and documentation can all refer
-- to the same organization without a lookup. It is a valid UUIDv7 with a zeroed random section.

INSERT INTO organization.organization (id, code, name, legal_name,
                                       base_currency, fiscal_year_start_month, timezone, status)
VALUES ('01900000-0000-7000-8000-000000000001',
        'MAIN',
        'Main Organization',
        NULL,
        'BDT',
        7,
        'Asia/Dhaka',
        'ACTIVE')
ON CONFLICT (code) DO NOTHING;

COMMENT ON TABLE organization.organization IS
    'Legal entities. Seeded with one row (code MAIN) so identity has a scope to attach the first '
        'user to. Rename it through the API; do not edit it here.';
