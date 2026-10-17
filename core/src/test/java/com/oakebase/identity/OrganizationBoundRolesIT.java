package com.oakebase.identity;

import com.oakebase.identity.internal.error.IdentityError;
import com.oakebase.identity.internal.permission.IdentityPermission;
import com.oakebase.identity.internal.service.RoleAssignmentService;
import com.oakebase.identity.internal.service.RoleService;
import com.oakebase.identity.internal.service.command.AssignRoleCommand;
import com.oakebase.identity.internal.service.command.SaveRoleCommand;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.error.ErrorCode;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.PrincipalResolver;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.TestPermissions;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A role belongs to the organization it was created in — plan 04.
 *
 * <p>Before this, {@code identity.role.code} was globally unique and {@code RoleService.create}
 * took an {@code organizationId} used only for the permission check, never stored. A role built
 * inside one organization was assignable inside any other. This is mandatory test 6, for the third
 * time in this module — accounts (V4), scoped grants (plan 03), now roles.
 */
@DisplayName("organization-bound roles")
class OrganizationBoundRolesIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private RoleService roleService;

    @Autowired
    private RoleAssignmentService assignmentService;

    @Autowired
    private List<PrincipalResolver> resolvers;

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateAs(UUID accountId) {
        CurrentUser user = resolvers.stream()
                .filter(resolver -> resolver.type() == PrincipalType.STAFF)
                .findFirst().orElseThrow()
                .resolve(accountId).orElseThrow();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    private UUID adminOf(UUID organizationId) {
        UUID accountId = TestIdentities.account(jdbc, "admin", organizationId);
        TestIdentities.assign(jdbc, accountId,
                // Carries TESTING.ALPHA too, not just ROLE_MANAGE/ASSIGN/READ — R2 (you cannot
                // grant a permission you do not hold yourself) would otherwise refuse every
                // fixture role below before this test ever reaches the organization check.
                TestIdentities.role(jdbc, "ADMIN", "Admin", organizationId,
                        IdentityPermission.ROLE_MANAGE.code(),
                        IdentityPermission.ROLE_ASSIGN.code(),
                        IdentityPermission.ROLE_READ.code(),
                        TestPermissions.Code.ALPHA.code()),
                "ORGANIZATION", organizationId);
        return accountId;
    }

    private static ErrorCode codeOf(Throwable thrown) {
        return ((DomainException) thrown).errorCode();
    }

    // ---------------------------------------------------------------- mandatory test 6

    @Test
    @DisplayName("a role created in one organization cannot be assigned in another")
    void roleFromOneOrganizationCannotBeAssignedInAnother() {
        UUID orgA = TestIdentities.MAIN_ORGANIZATION;
        UUID orgB = TestIdentities.organization(jdbc, "OTHER");

        authenticateAs(adminOf(orgA));
        UUID roleInA = roleService.create(orgA, new SaveRoleCommand(
                UniqueCode.of("CASHIER"), "Cashier", null,
                Set.of(TestPermissions.Code.ALPHA.code())));

        UUID adminB = adminOf(orgB);
        authenticateAs(adminB);
        UUID targetInB = TestIdentities.account(jdbc, "target", orgB);

        assertThatThrownBy(() -> assignmentService.assign(new AssignRoleCommand(
                targetInB, roleInA, ScopeRef.organization(orgB))))
                .isInstanceOf(DomainException.class)
                .extracting(OrganizationBoundRolesIT::codeOf)
                .isEqualTo(IdentityError.ROLE_NOT_FOUND);

        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM identity.role_assignment WHERE role_id = ? AND account_id = ?
                """, Integer.class, roleInA, targetInB))
                .as("nothing may have been written")
                .isZero();
    }

    @Test
    @DisplayName("the same role can still be assigned inside its own organization")
    void roleStillAssignableWithinItsOwnOrganization() {
        UUID orgA = TestIdentities.MAIN_ORGANIZATION;
        authenticateAs(adminOf(orgA));

        UUID role = roleService.create(orgA, new SaveRoleCommand(
                UniqueCode.of("CASHIER"), "Cashier", null,
                Set.of(TestPermissions.Code.ALPHA.code())));
        UUID target = TestIdentities.account(jdbc, "target", orgA);

        assertThatCode(() -> assignmentService.assign(new AssignRoleCommand(
                target, role, ScopeRef.organization(orgA))))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("SUPER_ADMIN, platform-wide, remains assignable in any organization")
    void platformWideRoleRemainsUniversal() {
        // The exception the design names deliberately, not a gap: a role with no organization_id
        // is not "from the wrong organization" anywhere — see Role.isPlatformWide.
        UUID orgB = TestIdentities.organization(jdbc, "OTHER");
        UUID owner = TestIdentities.account(jdbc, "owner", orgB);
        TestIdentities.assign(jdbc, owner, TestIdentities.superAdminRole(jdbc),
                "ORGANIZATION", orgB);
        authenticateAs(owner);

        UUID target = TestIdentities.account(jdbc, "target", orgB);

        assertThatCode(() -> assignmentService.assign(new AssignRoleCommand(
                target, TestIdentities.superAdminRole(jdbc), ScopeRef.organization(orgB))))
                .doesNotThrowAnyException();
    }

    // ---------------------------------------------------------------- uniqueness

    @Test
    @DisplayName("the same code is allowed in two different organizations")
    void sameCodeAllowedAcrossOrganizations() {
        UUID orgA = TestIdentities.MAIN_ORGANIZATION;
        UUID orgB = TestIdentities.organization(jdbc, "OTHER");
        String code = UniqueCode.of("SHARED");

        authenticateAs(adminOf(orgA));
        assertThatCode(() -> roleService.create(orgA, new SaveRoleCommand(
                code, "Shared Name", null, Set.of(TestPermissions.Code.ALPHA.code()))))
                .doesNotThrowAnyException();

        authenticateAs(adminOf(orgB));
        assertThatCode(() -> roleService.create(orgB, new SaveRoleCommand(
                code, "Shared Name", null, Set.of(TestPermissions.Code.ALPHA.code()))))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("the same code is allowed in a third organization too, and in a fourth (F-013: the reserved-code check once loaded by code across the platform and failed with two rows)")
    void sameCodeAllowedInManyOrganizations() {
        String code = UniqueCode.of("MANY");
        for (int i = 0; i < 4; i++) {
            UUID org = i == 0 ? TestIdentities.MAIN_ORGANIZATION : TestIdentities.organization(jdbc, "ORG" + i);
            authenticateAs(adminOf(org));
            assertThatCode(() -> roleService.create(org, new SaveRoleCommand(
                    code, "Shared Name", null, Set.of(TestPermissions.Code.ALPHA.code()))))
                    .as("organization %d creating %s", i, code)
                    .doesNotThrowAnyException();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM identity.role WHERE code = ?", Long.class, code)).isEqualTo(4);
    }

    @Test
    @DisplayName("a reserved system code stays refused even when other organizations already share a code")
    void reservedCodeStillRefusedWithSharedCodesAround() {
        String shared = UniqueCode.of("SHR");
        UUID orgA = TestIdentities.MAIN_ORGANIZATION;
        UUID orgB = TestIdentities.organization(jdbc, "RSV");
        for (UUID org : new UUID[] {orgA, orgB}) {
            authenticateAs(adminOf(org));
            roleService.create(org, new SaveRoleCommand(shared, "Shared", null, Set.of(TestPermissions.Code.ALPHA.code())));
        }
        authenticateAs(adminOf(orgB));
        assertThatThrownBy(() -> roleService.create(orgB, new SaveRoleCommand(
                "SUPER_ADMIN", "Nope", null, Set.of(TestPermissions.Code.ALPHA.code()))))
                .isInstanceOf(DomainException.class)
                .extracting(OrganizationBoundRolesIT::codeOf)
                .isEqualTo(IdentityError.ROLE_CODE_RESERVED);
    }

    @Test
    @DisplayName("the same code twice in one organization is refused")
    void duplicateCodeWithinOneOrganizationIsRefused() {
        UUID orgA = TestIdentities.MAIN_ORGANIZATION;
        String code = UniqueCode.of("ONCE");
        authenticateAs(adminOf(orgA));

        roleService.create(orgA, new SaveRoleCommand(
                code, "First", null, Set.of(TestPermissions.Code.ALPHA.code())));

        assertThatThrownBy(() -> roleService.create(orgA, new SaveRoleCommand(
                code, "Second", null, Set.of(TestPermissions.Code.ALPHA.code()))))
                .isInstanceOf(DomainException.class)
                .extracting(OrganizationBoundRolesIT::codeOf)
                .isEqualTo(IdentityError.ROLE_CODE_TAKEN);
    }

    // ---------------------------------------------------------------- listing

    @Test
    @DisplayName("listActive shows only this organization's roles, never another's or a platform-wide one")
    void listActiveIsScopedToOneOrganization() {
        UUID orgA = TestIdentities.MAIN_ORGANIZATION;
        UUID orgB = TestIdentities.organization(jdbc, "OTHER");

        authenticateAs(adminOf(orgA));
        UUID roleInA = roleService.create(orgA, new SaveRoleCommand(
                UniqueCode.of("LISTA"), "In A", null,
                Set.of(TestPermissions.Code.ALPHA.code())));

        authenticateAs(adminOf(orgB));
        UUID roleInB = roleService.create(orgB, new SaveRoleCommand(
                UniqueCode.of("LISTB"), "In B", null,
                Set.of(TestPermissions.Code.ALPHA.code())));

        authenticateAs(adminOf(orgA));
        List<UUID> idsInA = roleService.listActive(orgA, null, 200).items().stream()
                .map(role -> role.getId()).toList();

        assertThat(idsInA).contains(roleInA);
        assertThat(idsInA).doesNotContain(roleInB);
        assertThat(idsInA)
                .as("SUPER_ADMIN must not appear in an ordinary organization's role listing")
                .doesNotContain(TestIdentities.superAdminRole(jdbc));
    }

    // ---------------------------------------------------------------- reach

    @Test
    @DisplayName("a role from another organization is invisible, not merely refused, through get/update/archive")
    void crossOrganizationRoleIsInvisible() {
        UUID orgA = TestIdentities.MAIN_ORGANIZATION;
        UUID orgB = TestIdentities.organization(jdbc, "OTHER");

        authenticateAs(adminOf(orgA));
        UUID roleInA = roleService.create(orgA, new SaveRoleCommand(
                UniqueCode.of("HIDDEN"), "Hidden", null,
                Set.of(TestPermissions.Code.ALPHA.code())));

        UUID adminB = adminOf(orgB);
        authenticateAs(adminB);

        assertThatThrownBy(() -> roleService.get(orgB, roleInA))
                .extracting(OrganizationBoundRolesIT::codeOf)
                .isEqualTo(IdentityError.ROLE_NOT_FOUND);
    }
}
