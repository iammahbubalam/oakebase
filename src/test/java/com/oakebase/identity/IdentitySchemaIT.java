package com.oakebase.identity;

import com.oakebase.identity.internal.permission.IdentityPermission;
import com.oakebase.identity.internal.service.PermissionSyncService;
import com.oakebase.support.AbstractIntegrationTest;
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
        return prefix + (System.nanoTime() % 1000000);
    }

    private UUID account(String username) {
        return jdbc.queryForObject("""
                INSERT INTO identity.account (username, password_hash, display_name)
                VALUES (?, 'not-a-real-hash', 'Test User') RETURNING id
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
    @DisplayName("an account carries no organization — scope comes from assignments")
    void accountHasNoOrganization() {
        // Deliberate. Binding an account to one organization would make a user who spans two a
        // schema change instead of a second row.
        List<String> columns = jdbc.queryForList("""
                SELECT column_name FROM information_schema.columns
                WHERE table_schema = 'identity' AND table_name = 'account'
                """, String.class);

        assertThat(columns).doesNotContain("organization_id", "branch_id");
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
                INSERT INTO identity.account (username, password_hash, display_name, status)
                VALUES (?, 'h', 'n', 'SORT_OF_ACTIVE')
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
                INSERT INTO identity.role (code, name) VALUES (?, 'Tester') RETURNING id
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
                INSERT INTO identity.role (code, name) VALUES (?, 'Tester') RETURNING id
                """, UUID.class, unique("R"));
        UUID scopeId = UUID.randomUUID();

        jdbc.update("""
                INSERT INTO identity.role_assignment (account_id, role_id, scope_type, scope_id)
                VALUES (?, ?, 'BRANCH', ?)
                """, accountId, roleId, scopeId);

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO identity.role_assignment (account_id, role_id, scope_type, scope_id)
                VALUES (?, ?, 'BRANCH', ?)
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
                    (account_id, token_hash, family_id, device_id_hash, issued_at, expires_at)
                VALUES (?, ?, ?, 'device-hash', now(), now() - interval '1 day')
                """, accountId, unique("t"), UUID.randomUUID()))
                .hasMessageContaining("refresh_token_expiry_after_issue");
    }

    @Test
    @DisplayName("a refresh token requires a device — binding is not optional")
    void deviceBindingIsRequired() {
        UUID accountId = account(unique("u"));

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO identity.refresh_token
                    (account_id, token_hash, family_id, expires_at)
                VALUES (?, ?, ?, now() + interval '30 days')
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
                INSERT INTO identity.role (code, name) VALUES (?, 'Tester') RETURNING id
                """, UUID.class, unique("R"));

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO identity.role_permission (role_id, permission_code)
                VALUES (?, 'INVENTED.PERMISSION')
                """, roleId))
                .hasMessageContaining("role_permission_permission_fk");
    }
}
