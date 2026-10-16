package com.oakebase.identity;

import com.oakebase.identity.internal.permission.IdentityPermission;
import com.oakebase.identity.internal.service.PermissionSyncService;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The identity schema and the permission sync, against real PostgreSQL.
 *
 * <p>Most of these assert what the database <em>refuses</em>. A constraint that exists but does not
 * fire is worse than no constraint: it reads like protection in review, and there is nothing to
 * notice when the assumption behind it stops holding.
 */
@DisplayName("identity schema")
class IdentitySchemaIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PermissionSyncService permissionSync;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    private UUID account(String username) {
        return jdbc.queryForObject("""
                INSERT INTO identity.account
                    (organization_id, username, password_hash, display_name)
                VALUES ('01900000-0000-7000-8000-000000000001', ?, 'not-a-real-hash', 'Test User') RETURNING id
                """, UUID.class, username);
    }

    // ---------------------------------------------------------------- shape

    @Test
    @DisplayName("creates the six identity tables")
    void tables() {
        List<String> tables = jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'identity'",
                String.class);

        assertThat(tables).containsExactlyInAnyOrder(
                "account", "role", "permission", "role_permission",
                "role_assignment", "refresh_token");
    }

    @Test
    @DisplayName("an account belongs to exactly one organization, and to no location")
    void accountBelongsToOneOrganization() {
        // Deliberate, not incidental. A user carrying no organization would leave every
        // administrative endpoint with nothing to compare the caller's asserted scope against —
        // exactly the shape of the cross-organization administration hole this schema exists to
        // close. A second organization means a second account, with its own credentials, not a
        // second assignment on a shared one.
        //
        // No location_id, though: within an organization, reach is still the assignments' answer.
        List<String> columns = jdbc.queryForList("""
                SELECT column_name FROM information_schema.columns
                WHERE table_schema = 'identity' AND table_name = 'account'
                """, String.class);

        assertThat(columns).contains("organization_id");
        assertThat(columns).doesNotContain("location_id");
    }

    @Test
    @DisplayName("refuses an account with no organization")
    void organizationIsRequired() {
        // NOT NULL rather than a service check alone: an account nobody can place is an account
        // no administrator can be prevented from reaching.
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO identity.account (username, password_hash, display_name)
                VALUES (?, 'h', 'n')
                """, unique("u")))
                .hasMessageContaining("organization_id");
    }

    // ---------------------------------------------------------------- what it refuses

    @Test
    @DisplayName("refuses a duplicate username")
    void usernameIsUnique() {
        String username = unique("u");
        account(username);

        assertThatThrownBy(() -> account(username))
                .hasMessageContaining("account_username_unique");
    }

    @Test
    @DisplayName("refuses an unknown account status")
    void statusIsConstrained() {
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO identity.account
                    (organization_id, username, password_hash, display_name, status)
                VALUES ('01900000-0000-7000-8000-000000000001', ?, 'h', 'n', 'SORT_OF_ACTIVE')
                """, unique("u")))
                .hasMessageContaining("account_status_valid");
    }

    @Test
    @DisplayName("refuses a scope type the authorization engine does not know")
    void scopeTypeIsConstrained() {
        // The CHECK mirrors platform.api.security.ScopeType. Without it a typo'd scope would be
        // stored and then silently match nothing — which reads exactly like a correct denial.
        UUID accountId = account(unique("u"));
        UUID roleId = jdbc.queryForObject("""
                INSERT INTO identity.role (organization_id, code, name)
                VALUES ('01900000-0000-7000-8000-000000000001', ?, 'Tester') RETURNING id
                """, UUID.class, unique("R"));

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO identity.role_assignment (account_id, role_id, scope_type, scope_id)
                VALUES (?, ?, 'GALAXY', ?)
                """, accountId, roleId, UUID.randomUUID()))
                .hasMessageContaining("role_assignment_scope_type_valid");
    }

    @Test
    @DisplayName("refuses the same role twice in the same scope")
    void assignmentIsUnique() {
        UUID accountId = account(unique("u"));
        UUID roleId = jdbc.queryForObject("""
                INSERT INTO identity.role (organization_id, code, name)
                VALUES ('01900000-0000-7000-8000-000000000001', ?, 'Tester') RETURNING id
                """, UUID.class, unique("R"));
        UUID scopeId = UUID.randomUUID();

        jdbc.update("""
                INSERT INTO identity.role_assignment (account_id, role_id, scope_type, scope_id)
                VALUES (?, ?, 'LOCATION', ?)
                """, accountId, roleId, scopeId);

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO identity.role_assignment (account_id, role_id, scope_type, scope_id)
                VALUES (?, ?, 'LOCATION', ?)
                """, accountId, roleId, scopeId))
                .hasMessageContaining("role_assignment_unique");
    }

    @Test
    @DisplayName("refuses a permission code that is not MODULE.ACTION")
    void permissionCodeShapeIsConstrained() {
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO identity.permission (code, module, description)
                VALUES ('not a code', 'X', 'd')
                """))
                .hasMessageContaining("permission_code_shape");
    }

    @Test
    @DisplayName("refuses a refresh token that expires before it was issued")
    void tokenExpiryIsSane() {
        UUID accountId = account(unique("u"));

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO identity.refresh_token
                    (account_id, token_hash, family_id, device_id_hash,
                     family_started_at, issued_at, expires_at)
                VALUES (?, ?, ?, 'device-hash', now(), now(), now() - interval '1 day')
                """, accountId, unique("t"), UUID.randomUUID()))
                .hasMessageContaining("refresh_token_expiry_after_issue");
    }

    @Test
    @DisplayName("refuses a token whose family began after the token was issued")
    void familyStartCannotFollowIssue() {
        // family_started_at is what caps a session's absolute lifetime. A value in the future of
        // its own token would push the cap forward instead of anchoring it, which is precisely the
        // unbounded-session behaviour the column exists to stop.
        UUID accountId = account(unique("u"));

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO identity.refresh_token
                    (account_id, token_hash, family_id, device_id_hash,
                     family_started_at, issued_at, expires_at)
                VALUES (?, ?, ?, 'device-hash',
                        now() + interval '1 day', now(), now() + interval '30 days')
                """, accountId, unique("t"), UUID.randomUUID()))
                .hasMessageContaining("refresh_token_family_start_sane");
    }

    @Test
    @DisplayName("refuses a refresh token with no family start")
    void familyStartIsRequired() {
        UUID accountId = account(unique("u"));

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO identity.refresh_token
                    (account_id, token_hash, family_id, device_id_hash, expires_at)
                VALUES (?, ?, ?, 'device-hash', now() + interval '30 days')
                """, accountId, unique("t"), UUID.randomUUID()))
                .hasMessageContaining("family_started_at");
    }

    @Test
    @DisplayName("a refresh token requires a device — binding is not optional")
    void deviceBindingIsRequired() {
        UUID accountId = account(unique("u"));

        // family_started_at supplied so this insert fails on exactly one missing column — its own
        // requirement is asserted separately by familyStartIsRequired above.
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO identity.refresh_token
                    (account_id, token_hash, family_id, family_started_at, expires_at)
                VALUES (?, ?, ?, now(), now() + interval '30 days')
                """, accountId, unique("t"), UUID.randomUUID()))
                .hasMessageContaining("device_id_hash");
    }

    // ---------------------------------------------------------------- permission sync

    @Test
    @DisplayName("startup populated the catalog with every declared permission, not merely some")
    void catalogPopulated() {
        // Derived from the enum rather than a hand-written list. Naming two codes would let a
        // permission go missing from the sync without anything failing, and a permission that
        // never reaches this table is one no role can ever be granted.
        List<String> expected = Arrays.stream(IdentityPermission.values())
                .map(permission -> permission.code())
                .toList();

        List<String> codes = jdbc.queryForList(
                "SELECT code FROM identity.permission WHERE NOT stale", String.class);

        assertThat(expected).isNotEmpty();
        assertThat(codes)
                .containsAll(expected)
                .allSatisfy(code -> assertThat(code).matches("^[A-Z][A-Z0-9_]*\\.[A-Z][A-Z0-9_]*$"));
    }

    @Test
    @DisplayName("every permission row carries the description its enum declares")
    void catalogDescriptionsMatch() {
        // The catalog is what an administrator picks from. A row whose description drifted from the
        // enum would describe a capability the code no longer has.
        for (IdentityPermission permission : IdentityPermission.values()) {
            String stored = jdbc.queryForObject(
                    "SELECT description FROM identity.permission WHERE code = ?",
                    String.class, permission.code());

            assertThat(stored).isEqualTo(permission.description());
        }
    }

    @Test
    @DisplayName("syncing twice changes nothing — it is idempotent")
    void syncIsIdempotent() {
        // Runs on every boot, so a second pass must not churn rows or re-add what exists.
        PermissionSyncService.SyncResult second = permissionSync.sync();

        assertThat(second.added()).isZero();
        assertThat(second.updated()).isZero();
        assertThat(second.declared()).isPositive();
    }

    @Test
    @DisplayName("a permission no module declares is marked stale, never deleted")
    void vanishedPermissionIsMarkedStale() {
        // The behaviour that protects roles: deleting the row would strip the permission from
        // every role holding it, silently, with nothing to notice until someone lost access.
        jdbc.update("""
                INSERT INTO identity.permission (code, module, description)
                VALUES ('LEGACY.REMOVED', 'LEGACY', 'declared by a module that no longer exists')
                """);

        permissionSync.sync();

        Boolean stale = jdbc.queryForObject(
                "SELECT stale FROM identity.permission WHERE code = 'LEGACY.REMOVED'",
                Boolean.class);

        assertThat(stale).as("the row must survive, marked stale").isTrue();
        assertThat(permissionSync.liveCodes()).doesNotContain("LEGACY.REMOVED");
    }

    @Test
    @DisplayName("a role cannot reference a permission that was never declared")
    void rolePermissionIsConstrained() {
        UUID roleId = jdbc.queryForObject("""
                INSERT INTO identity.role (organization_id, code, name)
                VALUES ('01900000-0000-7000-8000-000000000001', ?, 'Tester') RETURNING id
                """, UUID.class, unique("R"));

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO identity.role_permission (role_id, permission_code)
                VALUES (?, 'INVENTED.PERMISSION')
                """, roleId))
                .hasMessageContaining("role_permission_permission_fk");
    }
}
