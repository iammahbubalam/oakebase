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
        String username = prefix + (System.nanoTime() % 1000000000L);
        return jdbc.queryForObject("""
                INSERT INTO identity.account
                    (organization_id, username, password_hash, display_name)
                VALUES (?, ?, '$2a$12$notarealhashusedonlybytestsxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx', ?)
                RETURNING id
                """, UUID.class, organizationId, username, "Test " + prefix);
    }

    /** A second organization, so cross-organization refusals have somewhere to point. */
    public static UUID organization(JdbcTemplate jdbc, String codePrefix) {
        return jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, ?) RETURNING id
                """, UUID.class,
                codePrefix + (System.nanoTime() % 100000000L), "Other Organization");
    }

    public static UUID role(JdbcTemplate jdbc, String codePrefix, String name, String... permissions) {
        return role(jdbc, codePrefix, name, MAIN_ORGANIZATION, permissions);
    }

    /** An ordinary role in a named organization — for tests that need two organizations to differ. */
    public static UUID role(JdbcTemplate jdbc, String codePrefix, String name, UUID organizationId,
                            String... permissions) {
        String code = codePrefix + (System.nanoTime() % 1000000000L);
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
        String code = "SYS" + (System.nanoTime() % 1000000000L);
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
