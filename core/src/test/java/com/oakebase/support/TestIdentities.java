package com.oakebase.support;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

/**
 * Seeds accounts for tests that need an authenticated caller.
 *
 * <p>Raw SQL rather than the services that create these rows. A test whose fixture is built by the
 * code under test can pass because the fixture and the assertion agree with each other and both are
 * wrong — the same reason {@code PublishedApiIT} seeds with SQL.
 */
public final class TestIdentities {

    /** The organization seeded by {@code V3__seed_organization.sql}. */
    public static final UUID MAIN_ORGANIZATION =
            UUID.fromString("01900000-0000-7000-8000-000000000001");

    private TestIdentities() {
    }

    /**
     * An account holding {@code SUPER_ADMIN} at the seeded organization.
     *
     * <p>For tests about something other than authorization — organization CRUD, virtual threads —
     * where a caller is now required but is not the subject of the test. Tests that are about
     * authorization build narrower accounts on purpose; a super admin would pass every check and
     * prove nothing.
     */
    public static UUID superAdmin(JdbcTemplate jdbc) {
        UUID accountId = account(jdbc, "admin");
        UUID roleId = superAdminRole(jdbc);
        assign(jdbc, accountId, roleId, "ORGANIZATION", MAIN_ORGANIZATION);
        return accountId;
    }

    /** An account with no roles at all — every permission check must deny it. */
    public static UUID accountWithoutRoles(JdbcTemplate jdbc) {
        return account(jdbc, "norole");
    }

    public static UUID account(JdbcTemplate jdbc, String prefix) {
        return account(jdbc, prefix, MAIN_ORGANIZATION);
    }

    /** An account in a named organization — for tests that need two organizations to differ. */
    public static UUID account(JdbcTemplate jdbc, String prefix, UUID organizationId) {
        String username = UniqueCode.username(prefix);
        return jdbc.queryForObject("""
                INSERT INTO identity.account
                    (organization_id, username, password_hash, display_name)
                VALUES (?, ?, '$2a$12$notarealhashusedonlybytestsxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx', ?)
                RETURNING id
                """, UUID.class, organizationId, username, "Test " + prefix);
    }

    /**
     * An org unit (core plan 25) with a unique code, under {@code parent} or at the top.
     */
    public static UUID orgUnit(JdbcTemplate jdbc, UUID organizationId, String codePrefix, UUID parent) {
        return jdbc.queryForObject("""
                INSERT INTO organization.org_unit (organization_id, parent_org_unit_id, kind, code, name)
                VALUES (?, ?, 'UNIT', ?, ?) RETURNING id
                """, UUID.class, organizationId, parent, UniqueCode.of(codePrefix), "Unit " + codePrefix);
    }

    /**
     * A location (core plan 25) of a system type, with exactly the capabilities named - not the type's
     * defaults, so a test says what the location can do. {@code parent} and {@code orgUnit} may be null.
     */
    public static UUID location(JdbcTemplate jdbc, UUID organizationId, String codePrefix, UUID parent,
                                UUID orgUnit, String typeCode, String... capabilities) {
        UUID locationId = jdbc.queryForObject("""
                INSERT INTO organization.location
                    (organization_id, parent_location_id, operated_by_org_unit_id, location_type_id, code, name)
                VALUES (?, ?, ?, (SELECT id FROM organization.location_type
                                  WHERE code = ? AND organization_id IS NULL), ?, ?)
                RETURNING id
                """, UUID.class, organizationId, parent, orgUnit, typeCode, UniqueCode.of(codePrefix),
                "Location " + codePrefix);
        for (String capability : capabilities) {
            jdbc.update("INSERT INTO organization.location_capability (location_id, capability) VALUES (?, ?)",
                    locationId, capability);
        }
        return locationId;
    }

    /**
     * A location of a system type, created the way the service creates one: with that type's default
     * capabilities, and (for the three old-style fixtures that need it) a negative-stock setting. For tests whose
     * raw SQL used to insert a shop or a stock location and want the same thing in one line.
     *
     * @param typeCode  a system location type: {@code STORE} sells, receives and holds; {@code WAREHOUSE}
     *                  receives and holds
     * @param status    {@code ACTIVE} or {@code ARCHIVED}; null means active
     */
    public static UUID locationOf(JdbcTemplate jdbc, String typeCode, UUID organizationId, String code, String name,
                                  String status, boolean allowNegativeStock) {
        UUID locationId = jdbc.queryForObject("""
                INSERT INTO organization.location (organization_id, location_type_id, code, name, status)
                VALUES (?, (SELECT id FROM organization.location_type WHERE code = ? AND organization_id IS NULL),
                        ?, ?, COALESCE(?, 'ACTIVE'))
                RETURNING id
                """, UUID.class, organizationId, typeCode, code, name, status);
        jdbc.update("""
                INSERT INTO organization.location_capability (location_id, capability)
                SELECT ?, c.capability
                FROM organization.location_type_capability c
                JOIN organization.location_type t ON t.id = c.location_type_id
                WHERE t.code = ? AND t.organization_id IS NULL
                """, locationId, typeCode);
        if (allowNegativeStock) {
            jdbc.update("INSERT INTO inventory.location_setting (location_id, allow_negative_stock) VALUES (?, true)",
                    locationId);
        }
        return locationId;
    }

    /**
     * The organization's system "In transit" location. {@code OrganizationService.create} makes one for
     * every organization; a test that inserts the organization with raw SQL needs to add it the same way.
     */
    public static UUID transitLocation(JdbcTemplate jdbc, UUID organizationId) {
        UUID locationId = jdbc.queryForObject("""
                INSERT INTO organization.location (organization_id, usage, code, name)
                VALUES (?, 'TRANSIT', 'SYS-TRANSIT', 'In transit') RETURNING id
                """, UUID.class, organizationId);
        jdbc.update("INSERT INTO organization.location_capability (location_id, capability) VALUES (?, 'HOLD_STOCK')",
                locationId);
        return locationId;
    }

    /** A second organization, so cross-organization refusals have somewhere to point. */
    public static UUID organization(JdbcTemplate jdbc, String codePrefix) {
        return jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, ?) RETURNING id
                """, UUID.class,
                UniqueCode.of(codePrefix), "Other Organization");
    }

    /**
     * The books a stock adjustment posts to (core plan 26): the four inventory account roles, mapped to postable
     * accounts, and one open fiscal period wide enough for any date a test uses. For organizations made with raw SQL,
     * which - unlike one created through the API - get no chart and no fiscal year of their own.
     */
    public static void withBooks(JdbcTemplate jdbc, UUID organizationId) {
        String[][] accounts = {
                {"1300", "Inventory", "ASSET", "DEBIT", "INVENTORY"},
                {"3900", "Opening Balance Equity", "EQUITY", "CREDIT", "OPENING_BALANCE_EQUITY"},
                {"4200", "Inventory Gain", "INCOME", "CREDIT", "INVENTORY_GAIN"},
                {"5200", "Inventory Loss", "EXPENSE", "DEBIT", "INVENTORY_LOSS"}};
        for (String[] account : accounts) {
            jdbc.update("""
                    INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, role)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, organizationId, account[0], account[1], account[2], account[3], account[4]);
        }
        UUID year = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, 'TEST', DATE '2020-01-01', DATE '2035-12-31') RETURNING id
                """, UUID.class, organizationId);
        jdbc.update("""
                INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on)
                VALUES (?, 1, DATE '2020-01-01', DATE '2035-12-31')
                """, year);
    }

    public static UUID role(JdbcTemplate jdbc, String codePrefix, String name, String... permissions) {
        return role(jdbc, codePrefix, name, MAIN_ORGANIZATION, permissions);
    }

    /** An ordinary role in a named organization — for tests that need two organizations to differ. */
    public static UUID role(JdbcTemplate jdbc, String codePrefix, String name, UUID organizationId,
                            String... permissions) {
        String code = UniqueCode.of(codePrefix);
        UUID roleId = jdbc.queryForObject("""
                INSERT INTO identity.role (organization_id, code, name) VALUES (?, ?, ?) RETURNING id
                """, UUID.class, organizationId, code, name);

        for (String permission : permissions) {
            jdbc.update("""
                    INSERT INTO identity.role_permission (role_id, permission_code) VALUES (?, ?)
                    """, roleId, permission);
        }
        return roleId;
    }

    /**
     * {@code SUPER_ADMIN} is matched by code, so this variant keeps the code exact.
     *
     * <p>{@code ON CONFLICT (code)} alone no longer resolves: plan 04 replaced the single global
     * {@code UNIQUE (code)} with two partial indexes, one per organization and one for
     * platform-wide roles. Postgres only matches a partial unique index for conflict resolution
     * when the {@code WHERE} clause here repeats its predicate exactly — {@code SUPER_ADMIN} is
     * platform-wide, so this names {@code role_code_unique_platform}'s own condition.
     */
    public static UUID superAdminRole(JdbcTemplate jdbc) {
        return jdbc.queryForObject("""
                INSERT INTO identity.role (code, name, system_role) VALUES (?, ?, true)
                ON CONFLICT (code) WHERE organization_id IS NULL DO UPDATE SET name = excluded.name
                RETURNING id
                """, UUID.class, "SUPER_ADMIN", "Super Admin");
    }

    /**
     * A system role with a unique code, for tests about immutability.
     *
     * <p>Distinct from {@link #superAdminRole} on purpose. {@code SUPER_ADMIN} is shared by every
     * test in the run — it is matched by code, so there can only be one — and a test that adds a
     * permission to it changes what a super admin's grant list looks like everywhere else.
     */
    public static UUID systemRole(JdbcTemplate jdbc, String... permissions) {
        String code = UniqueCode.of("SYS");
        UUID roleId = jdbc.queryForObject("""
                INSERT INTO identity.role (code, name, system_role)
                VALUES (?, 'Seeded Role', true) RETURNING id
                """, UUID.class, code);

        for (String permission : permissions) {
            jdbc.update("""
                    INSERT INTO identity.role_permission (role_id, permission_code) VALUES (?, ?)
                    """, roleId, permission);
        }
        return roleId;
    }

    public static void assign(JdbcTemplate jdbc, UUID accountId, UUID roleId,
                              String scopeType, UUID scopeId) {
        jdbc.update("""
                INSERT INTO identity.role_assignment (account_id, role_id, scope_type, scope_id)
                VALUES (?, ?, ?, ?)
                """, accountId, roleId, scopeType, scopeId);
    }
}
