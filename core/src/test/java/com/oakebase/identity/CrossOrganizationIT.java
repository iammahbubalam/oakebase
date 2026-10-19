package com.oakebase.identity;

import com.oakebase.identity.internal.error.IdentityError;
import com.oakebase.identity.internal.permission.IdentityPermission;
import com.oakebase.identity.internal.service.RoleAssignmentService;
import com.oakebase.identity.internal.service.UserService;
import com.oakebase.identity.internal.service.command.AssignRoleCommand;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.error.ErrorCode;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.PrincipalResolver;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Mandatory test 6, for the identity module's own write paths.
 *
 * <p>{@code AuthorizationIT} proves the authorization <em>engine</em> refuses a scope the caller
 * does not hold. That is a different claim from the one these tests make, and the gap between them
 * is where the worst defect in this module lived: every administrative endpoint read
 *
 * <pre>{@code
 * POST /api/v1/users/{accountId}/password?organizationId={orgId}
 * }</pre>
 *
 * <p>and checked only "does the caller hold {@code USER_MANAGE} in {@code orgId}". Both values came
 * from the caller. Nothing related them. So an administrator sent <em>their own</em> organization
 * id — which they legitimately hold — together with any account id in the system, the check passed,
 * and the password changed. The permission check was real; it guarded the wrong noun.
 *
 * <p>Each test below names an account in another organization and expects
 * {@code IDENTITY.ACCOUNT_NOT_FOUND} — not {@code COMMON.FORBIDDEN}. Rule 16: a 403 confirms the id
 * is real, and the pair of answers is then a way to enumerate accounts.
 */
@DisplayName("cross-organization administration")
class CrossOrganizationIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UserService users;

    @Autowired
    private RoleAssignmentService assignments;

    @Autowired
    private List<PrincipalResolver> resolvers;

    private UUID organizationA;
    private UUID organizationB;
    private UUID adminOfA;
    private UUID victimInB;

    @BeforeEach
    void setUp() {
        organizationA = TestIdentities.MAIN_ORGANIZATION;
        organizationB = TestIdentities.organization(jdbc, "OTHER");

        adminOfA = TestIdentities.account(jdbc, "admin-a", organizationA);
        TestIdentities.assign(jdbc, adminOfA,
                TestIdentities.role(jdbc, "USERADMIN", "User Admin",
                        IdentityPermission.USER_MANAGE.code(),
                        IdentityPermission.USER_READ.code(),
                        IdentityPermission.SESSION_REVOKE.code(),
                        // Held genuinely, and only in organization A. Without it the assignment
                        // test below would stop at the permission check and never reach the
                        // organization check it exists to exercise.
                        IdentityPermission.ROLE_ASSIGN.code()),
                "ORGANIZATION", organizationA);

        victimInB = TestIdentities.account(jdbc, "victim-b", organizationB);
        TestIdentities.assign(jdbc, victimInB, TestIdentities.superAdminRole(jdbc),
                "ORGANIZATION", organizationB);

        authenticateAs(adminOfA);
    }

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

    private static ErrorCode codeOf(Throwable thrown) {
        return ((DomainException) thrown).errorCode();
    }

    // ---------------------------------------------------------------- the attack

    @Test
    @DisplayName("cannot reset the password of an account in another organization")
    void cannotResetAnOutsidersPassword() {
        String hashBefore = passwordHashOf(victimInB);

        assertThatThrownBy(() -> users.changePassword(organizationA, victimInB, "taken-over"))
                .isInstanceOf(DomainException.class)
                .extracting(CrossOrganizationIT::codeOf)
                .isEqualTo(IdentityError.ACCOUNT_NOT_FOUND);

        assertThat(passwordHashOf(victimInB))
                .as("the credential must be untouched; changing it is a full account takeover")
                .isEqualTo(hashBefore);
    }

    @Test
    @DisplayName("cannot disable an account in another organization")
    void cannotDisableAnOutsider() {
        assertThatThrownBy(() -> users.disable(organizationA, victimInB))
                .extracting(CrossOrganizationIT::codeOf)
                .isEqualTo(IdentityError.ACCOUNT_NOT_FOUND);

        assertThat(statusOf(victimInB)).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("cannot enable an account in another organization")
    void cannotEnableAnOutsider() {
        jdbc.update("UPDATE identity.account SET status = 'DISABLED' WHERE id = ?", victimInB);

        assertThatThrownBy(() -> users.enable(organizationA, victimInB))
                .extracting(CrossOrganizationIT::codeOf)
                .isEqualTo(IdentityError.ACCOUNT_NOT_FOUND);

        assertThat(statusOf(victimInB)).isEqualTo("DISABLED");
    }

    @Test
    @DisplayName("cannot read an account in another organization")
    void cannotReadAnOutsider() {
        assertThatThrownBy(() -> users.get(organizationA, victimInB))
                .extracting(CrossOrganizationIT::codeOf)
                .isEqualTo(IdentityError.ACCOUNT_NOT_FOUND);
    }

    @Test
    @DisplayName("cannot end the sessions of an account in another organization")
    void cannotRevokeAnOutsidersSessions() {
        assertThatThrownBy(() -> users.revokeSessions(organizationA, victimInB))
                .extracting(CrossOrganizationIT::codeOf)
                .isEqualTo(IdentityError.ACCOUNT_NOT_FOUND);
    }

    @Test
    @DisplayName("cannot enumerate the roles of an account in another organization")
    void cannotListAnOutsidersRoles() {
        // The grant list of another organization's staff is a map of who is worth attacking there.
        assertThatThrownBy(() -> assignments.forAccount(victimInB, organizationA))
                .extracting(CrossOrganizationIT::codeOf)
                .isEqualTo(IdentityError.ACCOUNT_NOT_FOUND);
    }

    @Test
    @DisplayName("cannot grant an outsider a role inside this organization")
    void cannotAssignARoleToAnOutsider() {
        UUID role = TestIdentities.role(jdbc, "PLAIN", "Plain Role", "ORGANIZATION.READ");

        assertThatThrownBy(() -> assignments.assign(new AssignRoleCommand(
                victimInB, role, ScopeRef.organization(organizationA))))
                .extracting(CrossOrganizationIT::codeOf)
                .isEqualTo(IdentityError.ACCOUNT_NOT_FOUND);
    }

    @Test
    @DisplayName("the list shows only this organization's staff")
    void listIsScopedToOneOrganization() {
        // A fresh organization, not organizationA: that is the shared MAIN_ORGANIZATION, where every
        // test's superAdmin() adds an account, so past one page (200, sorted by username) whether
        // adminOfA appeared depended on how many test classes ran first.
        UUID organizationC = TestIdentities.organization(jdbc, "LIST");
        UUID adminOfC = TestIdentities.account(jdbc, "admin-c", organizationC);
        TestIdentities.assign(jdbc, adminOfC,
                TestIdentities.role(jdbc, "USERREAD", "User Reader", organizationC,
                        IdentityPermission.USER_READ.code()),
                "ORGANIZATION", organizationC);
        UUID colleagueInC = TestIdentities.account(jdbc, "colleague-c", organizationC);
        authenticateAs(adminOfC);

        List<UUID> listed = users.list(organizationC, null, null, 200).items().stream()
                .map(entry -> entry.account().getId())
                .toList();

        assertThat(listed)
                .as("exactly this organization's staff — another organization's must not appear")
                .containsExactlyInAnyOrder(adminOfC, colleagueInC)
                .doesNotContain(victimInB);
    }

    // ---------------------------------------------------------------- the positive control

    @Test
    @DisplayName("the same administrator can still administer their own organization")
    void ownOrganizationStillWorks() {
        // Without this, every test above would also pass against an implementation that refuses
        // everything — which would prove nothing about scope.
        UUID colleague = TestIdentities.account(jdbc, "colleague", organizationA);

        assertThatCode(() -> users.changePassword(organizationA, colleague, "a-new-password"))
                .doesNotThrowAnyException();
        assertThatCode(() -> users.disable(organizationA, colleague))
                .doesNotThrowAnyException();

        assertThat(statusOf(colleague)).isEqualTo("DISABLED");
    }

    private String passwordHashOf(UUID accountId) {
        return jdbc.queryForObject(
                "SELECT password_hash FROM identity.account WHERE id = ?", String.class, accountId);
    }

    private String statusOf(UUID accountId) {
        return jdbc.queryForObject(
                "SELECT status FROM identity.account WHERE id = ?", String.class, accountId);
    }
}
