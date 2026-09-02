package com.oakebase.identity;

import com.oakebase.identity.internal.permission.IdentityPermission;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.PrincipalResolver;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The authorization decision: permission <em>and</em> scope, both, every time.
 *
 * <p>This is the security core of the module. A permission check without a scope check is a
 * cross-branch data leak — a manager who may adjust stock at their own warehouse must not reach
 * another one by supplying a different id — and it is the specific hazard of a multi-branch system.
 *
 * <p>Fixtures are seeded with raw SQL rather than through the services that normally create them.
 * A fixture built by the code under test can agree with a buggy implementation and pass.
 */
@DisplayName("authorization")
class AuthorizationIT extends AbstractIntegrationTest {

    private static final IdentityPermission PERMISSION = IdentityPermission.ROLE_MANAGE;
    private static final IdentityPermission OTHER_PERMISSION = IdentityPermission.ROLE_ASSIGN;

    @Autowired
    private AuthorizationService authorization;

    @Autowired
    private List<PrincipalResolver> resolvers;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    // ---------------------------------------------------------------- fixtures

    private UUID organization() {
        return jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Test Org')
                RETURNING id
                """, UUID.class, "O" + (System.nanoTime() % 100000000L));
    }

    private UUID branch(UUID organizationId) {
        return jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name)
                VALUES (?, ?, 'Test Branch') RETURNING id
                """, UUID.class, organizationId, "B" + (System.nanoTime() % 100000000L));
    }

    private UUID warehouse(UUID organizationId) {
        return jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name)
                VALUES (?, ?, 'Test Warehouse') RETURNING id
                """, UUID.class, organizationId, "W" + (System.nanoTime() % 100000000L));
    }

    private UUID staffHolding(String scopeType, UUID scopeId, IdentityPermission... permissions) {
        UUID accountId = TestIdentities.account(jdbc, "staff", organization());
        String[] codes = new String[permissions.length];
        for (int i = 0; i < permissions.length; i++) {
            codes[i] = permissions[i].code();
        }
        UUID roleId = TestIdentities.role(jdbc, "ROLE", "Test Role", codes);
        TestIdentities.assign(jdbc, accountId, roleId, scopeType, scopeId);
        return accountId;
    }

    /** Resolves the account exactly as the filter does, then puts it in the security context. */
    private CurrentUser authenticateAs(UUID accountId) {
        CurrentUser user = resolver().resolve(accountId).orElseThrow(
                () -> new AssertionError("resolver refused an account the test expected to resolve"));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
        return user;
    }

    private PrincipalResolver resolver() {
        return resolvers.stream()
                .filter(r -> r.type() == PrincipalType.STAFF)
                .findFirst()
                .orElseThrow();
    }

    // ---------------------------------------------------------------- scope

    @Nested
    @DisplayName("scope")
    class Scope {

        @Test
        @DisplayName("a grant applies at the exact scope it was made")
        void exactScope() {
            UUID org = organization();
            UUID warehouse = warehouse(org);
            authenticateAs(staffHolding("WAREHOUSE", warehouse, PERMISSION));

            assertThat(authorization.has(PERMISSION, ScopeRef.warehouse(warehouse))).isTrue();
        }

        @Test
        @DisplayName("a grant at one warehouse does not reach another")
        void doesNotLeakSideways() {
            // The cross-branch leak, stated plainly. Holding the permission is not enough; the
            // target has to be inside a scope this account was actually assigned.
            UUID org = organization();
            UUID mine = warehouse(org);
            UUID theirs = warehouse(org);
            authenticateAs(staffHolding("WAREHOUSE", mine, PERMISSION));

            assertThat(authorization.has(PERMISSION, ScopeRef.warehouse(theirs))).isFalse();
        }

        @Test
        @DisplayName("a grant at one branch does not reach another")
        void branchesAreIsolated() {
            UUID org = organization();
            UUID mine = branch(org);
            UUID theirs = branch(org);
            authenticateAs(staffHolding("BRANCH", mine, PERMISSION));

            assertThat(authorization.has(PERMISSION, ScopeRef.branch(theirs))).isFalse();
        }

        @Test
        @DisplayName("a grant at the organization cascades to its branches")
        void organizationCoversBranches() {
            UUID org = organization();
            UUID branch = branch(org);
            authenticateAs(staffHolding("ORGANIZATION", org, PERMISSION));

            assertThat(authorization.has(PERMISSION, ScopeRef.branch(branch))).isTrue();
        }

        @Test
        @DisplayName("a grant at the organization cascades to its warehouses")
        void organizationCoversWarehouses() {
            UUID org = organization();
            UUID warehouse = warehouse(org);
            authenticateAs(staffHolding("ORGANIZATION", org, PERMISSION));

            assertThat(authorization.has(PERMISSION, ScopeRef.warehouse(warehouse))).isTrue();
        }

        @Test
        @DisplayName("a grant at a branch does not reach a warehouse — they are siblings")
        void branchDoesNotCoverWarehouse() {
            // Branch and warehouse both hang off the organization; neither contains the other.
            // Assuming otherwise would hand every branch manager the whole company's stock.
            UUID org = organization();
            UUID branch = branch(org);
            UUID warehouse = warehouse(org);
            authenticateAs(staffHolding("BRANCH", branch, PERMISSION));

            assertThat(authorization.has(PERMISSION, ScopeRef.warehouse(warehouse))).isFalse();
        }

        @Test
        @DisplayName("a grant does not cascade upward")
        void doesNotCascadeUpward() {
            // Holding a permission at one warehouse must not confer it over the organization,
            // which would include every other warehouse and branch in it.
            UUID org = organization();
            UUID warehouse = warehouse(org);
            authenticateAs(staffHolding("WAREHOUSE", warehouse, PERMISSION));

            assertThat(authorization.has(PERMISSION, ScopeRef.organization(org))).isFalse();
        }

        @Test
        @DisplayName("a grant in one organization does not reach another")
        void organizationsAreIsolated() {
            UUID mine = organization();
            UUID theirs = organization();
            UUID theirWarehouse = warehouse(theirs);
            authenticateAs(staffHolding("ORGANIZATION", mine, PERMISSION));

            assertThat(authorization.has(PERMISSION, ScopeRef.warehouse(theirWarehouse))).isFalse();
        }
    }

    // ---------------------------------------------------------------- permission

    @Nested
    @DisplayName("permission")
    class PermissionChecks {

        @Test
        @DisplayName("holding one permission does not confer another")
        void permissionsAreDistinct() {
            UUID org = organization();
            authenticateAs(staffHolding("ORGANIZATION", org, PERMISSION));

            assertThat(authorization.has(OTHER_PERMISSION, ScopeRef.organization(org))).isFalse();
        }

        @Test
        @DisplayName("an account with no roles holds nothing")
        void noRolesHoldsNothing() {
            UUID org = organization();
            authenticateAs(TestIdentities.accountWithoutRoles(jdbc));

            assertThat(authorization.has(PERMISSION, ScopeRef.organization(org))).isFalse();
        }

        @Test
        @DisplayName("an archived role grants nothing")
        void archivedRoleGrantsNothing() {
            // Archiving is how a role is withdrawn from everyone at once, without hunting down
            // every assignment referencing it. If archiving did not take effect here it would be
            // a withdrawal that silently did not happen.
            UUID org = organization();
            UUID accountId = TestIdentities.account(jdbc, "staff", organization());
            UUID roleId = TestIdentities.role(jdbc, "ROLE", "Test Role", PERMISSION.code());
            TestIdentities.assign(jdbc, accountId, roleId, "ORGANIZATION", org);

            jdbc.update("UPDATE identity.role SET status = 'ARCHIVED' WHERE id = ?", roleId);

            authenticateAs(accountId);
            assertThat(authorization.has(PERMISSION, ScopeRef.organization(org))).isFalse();
        }

        @Test
        @DisplayName("require throws FORBIDDEN, and says nothing about what was missing")
        void requireDenies() {
            UUID org = organization();
            authenticateAs(TestIdentities.accountWithoutRoles(jdbc));

            assertThatThrownBy(() -> authorization.require(PERMISSION, ScopeRef.organization(org)))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.FORBIDDEN);
        }

        @Test
        @DisplayName("require passes silently when the grant is held")
        void requireAllows() {
            UUID org = organization();
            authenticateAs(staffHolding("ORGANIZATION", org, PERMISSION));

            assertThatCode(() -> authorization.require(PERMISSION, ScopeRef.organization(org)))
                    .doesNotThrowAnyException();
        }
    }

    // ---------------------------------------------------------------- super admin

    @Nested
    @DisplayName("super admin")
    class SuperAdmin {

        @Test
        @DisplayName("passes every permission at every scope, including scopes never assigned")
        void bypassesEverything() {
            // An explicit branch, not a role holding every permission: a role listing them all
            // would silently miss a new module's permissions until someone extended it, and that
            // gap is invisible until the owner cannot do something they own.
            UUID assigned = organization();
            UUID unrelated = organization();
            UUID unrelatedWarehouse = warehouse(unrelated);

            UUID accountId = TestIdentities.account(jdbc, "owner", organization());
            TestIdentities.assign(jdbc, accountId, TestIdentities.superAdminRole(jdbc),
                    "ORGANIZATION", assigned);

            CurrentUser user = authenticateAs(accountId);

            assertThat(user.superAdmin()).isTrue();
            assertThat(user.permissionCodes())
                    .as("the bypass is a branch in the service, not a pile of granted permissions")
                    .isEmpty();
            assertThat(authorization.has(PERMISSION, ScopeRef.warehouse(unrelatedWarehouse)))
                    .isTrue();
            assertThat(authorization.has(OTHER_PERMISSION, ScopeRef.organization(unrelated)))
                    .isTrue();
        }
    }

    // ---------------------------------------------------------------- resolution

    @Nested
    @DisplayName("resolution")
    class Resolution {

        @Test
        @DisplayName("a disabled account resolves to nothing, so revocation is immediate")
        void disabledResolvesEmpty() {
            UUID accountId = TestIdentities.account(jdbc, "staff", organization());
            jdbc.update("UPDATE identity.account SET status = 'DISABLED' WHERE id = ?", accountId);

            assertThat(resolver().resolve(accountId)).isEmpty();
        }

        @Test
        @DisplayName("a locked account resolves to nothing while the lock holds")
        void lockedResolvesEmpty() {
            UUID accountId = TestIdentities.account(jdbc, "staff", organization());
            jdbc.update("""
                    UPDATE identity.account
                    SET status = 'LOCKED', locked_until = now() + interval '15 minutes'
                    WHERE id = ?
                    """, accountId);

            assertThat(resolver().resolve(accountId)).isEmpty();
        }

        @Test
        @DisplayName("an expired lock resolves normally — the lock is spent")
        void expiredLockResolves() {
            UUID accountId = TestIdentities.account(jdbc, "staff", organization());
            jdbc.update("""
                    UPDATE identity.account
                    SET status = 'LOCKED', locked_until = now() - interval '1 minute'
                    WHERE id = ?
                    """, accountId);

            assertThat(resolver().resolve(accountId)).isPresent();
        }

        @Test
        @DisplayName("an unknown id resolves to nothing rather than throwing")
        void unknownResolvesEmpty() {
            assertThat(resolver().resolve(UUID.randomUUID())).isEmpty();
            assertThat(resolver().resolve(null)).isEmpty();
        }

        @Test
        @DisplayName("with no authenticated caller, everything denies")
        void noCallerDenies() {
            // Default deny. A scheduled job or an event handler reaching a checked service without
            // establishing a caller must be refused, not waved through.
            SecurityContextHolder.clearContext();
            UUID org = organization();

            assertThat(authorization.has(PERMISSION, ScopeRef.organization(org))).isFalse();
            assertThatThrownBy(() -> authorization.current())
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.UNAUTHENTICATED);
        }

        @Test
        @DisplayName("resolution reports the account's own display name")
        void resolvesDisplayName() {
            UUID accountId = TestIdentities.account(jdbc, "staff", organization());

            Optional<CurrentUser> resolved = resolver().resolve(accountId);

            assertThat(resolved).isPresent();
            assertThat(resolved.get().type()).isEqualTo(PrincipalType.STAFF);
            assertThat(resolved.get().displayName()).isNotBlank();
        }
    }
}
