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

-- The system location types every company can use (organization_id NULL = system, read-only).
-- A company adds its own through the API; none of these codes is ever branched on in code (rule 20).
INSERT INTO organization.location_type (code, name)
VALUES ('STORE', 'Store'),
       ('WAREHOUSE', 'Warehouse'),
       ('COLD_STORAGE', 'Cold storage'),
       ('COLLECTION_POINT', 'Collection point'),
       ('PRODUCTION', 'Production'),
       ('STOCK_ROOM', 'Stock room'),
       ('QUARANTINE', 'Quarantine'),
       ('PACKAGING', 'Packaging'),
       ('OFFICE', 'Office')
ON CONFLICT (code) WHERE organization_id IS NULL DO NOTHING;

-- Their default capabilities: a store sells, receives and holds; a warehouse-like place holds and
-- receives; a sub-area only holds; an office does nothing with stock.
INSERT INTO organization.location_type_capability (location_type_id, capability)
SELECT t.id, c.capability
FROM organization.location_type t
         JOIN (VALUES ('STORE', 'HOLD_STOCK'), ('STORE', 'SELL'), ('STORE', 'RECEIVE'),
                      ('WAREHOUSE', 'HOLD_STOCK'), ('WAREHOUSE', 'RECEIVE'),
                      ('COLD_STORAGE', 'HOLD_STOCK'), ('COLD_STORAGE', 'RECEIVE'),
                      ('COLLECTION_POINT', 'HOLD_STOCK'), ('COLLECTION_POINT', 'RECEIVE'),
                      ('PRODUCTION', 'HOLD_STOCK'), ('PRODUCTION', 'RECEIVE'),
                      ('STOCK_ROOM', 'HOLD_STOCK'), ('QUARANTINE', 'HOLD_STOCK'),
                      ('PACKAGING', 'HOLD_STOCK')) AS c(code, capability) ON c.code = t.code
WHERE t.organization_id IS NULL
ON CONFLICT DO NOTHING;

-- Every organization has exactly one system "In transit" location. OrganizationService.create makes it
-- for every organization created through the API; this is the seeded one's.
INSERT INTO organization.location (organization_id, usage, code, name)
VALUES ('01900000-0000-7000-8000-000000000001', 'TRANSIT', 'SYS-TRANSIT', 'In transit')
ON CONFLICT (organization_id, code) DO NOTHING;
INSERT INTO organization.location_capability (location_id, capability)
SELECT id, 'HOLD_STOCK'
FROM organization.location
WHERE organization_id = '01900000-0000-7000-8000-000000000001' AND usage = 'TRANSIT'
ON CONFLICT DO NOTHING;

COMMENT ON TABLE organization.organization IS
    'Legal entities. Seeded with one row (code MAIN) so identity has a scope to attach the first '
        'user to. Rename it through the API; do not edit it here.';
