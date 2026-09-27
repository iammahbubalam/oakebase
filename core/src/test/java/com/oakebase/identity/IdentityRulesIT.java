package com.oakebase.identity;

import com.oakebase.identity.internal.error.IdentityError;
import com.oakebase.identity.internal.permission.IdentityPermission;
import com.oakebase.identity.internal.service.RefreshTokenService;
import com.oakebase.identity.internal.service.RoleAssignmentService;
import com.oakebase.identity.internal.service.RoleService;
import com.oakebase.identity.internal.service.UserService;
import com.oakebase.identity.internal.service.command.AssignRoleCommand;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.error.ErrorCode;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.PrincipalResolver;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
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
 * Four service rules that survived deletion with the entire suite green.
 *
 * <p>Each was found by mutation: the guard was replaced with {@code if (false)} or removed
 * outright, {@code ./mvnw verify} was run, and every test still passed. A rule nothing asserts is a
 * rule the next refactor deletes by accident — and each of these has a comment beside it explaining
 * why it matters, which is precisely the kind of thing a reader trusts without checking.
 */
@DisplayName("identity service rules")
class IdentityRulesIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private RoleService roles;

    @Autowired
    private RoleAssignmentService assignments;

    @Autowired
    private UserService users;

    @Autowired
    private RefreshTokenService sessions;

    @Autowired
    private List<PrincipalResolver> resolvers;

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private void asSuperAdmin() {
        UUID accountId = TestIdentities.account(jdbc, "ruleadmin");
        TestIdentities.assign(jdbc, accountId, TestIdentities.superAdminRole(jdbc),
                "ORGANIZATION", TestIdentities.MAIN_ORGANIZATION);
        authenticateAs(accountId);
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

    private UUID branchIn(UUID organizationId, String prefix) {
        return jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name)
                VALUES (?, ?, ?) RETURNING id
                """, UUID.class, organizationId,
                UniqueCode.of(prefix), prefix);
    }

    // ---------------------------------------------------------------- archived roles

    @Nested
    @DisplayName("an archived role")
    class ArchivedRole {

        @Test
        @DisplayName("cannot be assigned")
        void cannotBeAssigned() {
            // Archiving is how a role is taken out of service. If it can still be granted,
            // archiving means nothing and the permissions it carries keep spreading.
            asSuperAdmin();
            UUID roleId = TestIdentities.role(jdbc, "ARCH", "Archived", "ORGANIZATION.READ");
            jdbc.update("UPDATE identity.role SET status = 'ARCHIVED' WHERE id = ?", roleId);

            UUID target = TestIdentities.account(jdbc, "target");

            assertThatThrownBy(() -> assignments.assign(new AssignRoleCommand(
                    target, roleId, ScopeRef.organization(TestIdentities.MAIN_ORGANIZATION))))
                    .isInstanceOf(DomainException.class)
                    .extracting(IdentityRulesIT::codeOf)
                    .isEqualTo(IdentityError.ROLE_NOT_FOUND);
        }

        @Test
        @DisplayName("an active one still can — the refusal is about the status, not the path")
        void anActiveOneStillCan() {
            asSuperAdmin();
            UUID roleId = TestIdentities.role(jdbc, "LIVE", "Live", "ORGANIZATION.READ");
            UUID target = TestIdentities.account(jdbc, "target");

            assertThatCode(() -> assignments.assign(new AssignRoleCommand(
                    target, roleId, ScopeRef.organization(TestIdentities.MAIN_ORGANIZATION))))
                    .doesNotThrowAnyException();
        }
    }

    // ---------------------------------------------------------------- archiving in use

    @Nested
    @DisplayName("archiving a role")
    class ArchivingARole {

        @Test
        @DisplayName("is refused while somebody still holds it")
        void isRefusedWhileHeld() {
            // Otherwise archiving silently strips every holder's permissions: PrincipalLookup
            // skips assignments whose role is not ACTIVE, so the access disappears with nothing
            // to notice until someone finds they cannot do their job.
            asSuperAdmin();
            UUID roleId = TestIdentities.role(jdbc, "HELD", "Held", "ORGANIZATION.READ");
            UUID holder = TestIdentities.account(jdbc, "holder");
            TestIdentities.assign(jdbc, holder, roleId,
                    "ORGANIZATION", TestIdentities.MAIN_ORGANIZATION);

            assertThatThrownBy(() -> roles.archive(TestIdentities.MAIN_ORGANIZATION, roleId))
                    .isInstanceOf(DomainException.class)
                    .extracting(IdentityRulesIT::codeOf)
                    .isEqualTo(IdentityError.ROLE_IN_USE);

            assertThat(statusOf(roleId)).isEqualTo("ACTIVE");
        }

        @Test
        @DisplayName("succeeds once nobody holds it")
        void succeedsWhenUnheld() {
            asSuperAdmin();
            UUID roleId = TestIdentities.role(jdbc, "FREE", "Free", "ORGANIZATION.READ");

            assertThatCode(() -> roles.archive(TestIdentities.MAIN_ORGANIZATION, roleId))
                    .doesNotThrowAnyException();
            assertThat(statusOf(roleId)).isEqualTo("ARCHIVED");
        }

        private String statusOf(UUID roleId) {
            return jdbc.queryForObject(
                    "SELECT status FROM identity.role WHERE id = ?", String.class, roleId);
        }
    }

    // ---------------------------------------------------------------- dismissal

    @Nested
    @DisplayName("disabling an account")
    class Disabling {

        @Test
        @DisplayName("ends its sessions immediately")
        void endsSessionsImmediately() {
            // The access token cannot be revoked, so it survives its remaining fifteen minutes
            // either way — but the refresh token lives thirty days. Without this, a dismissed
            // employee keeps working for a month. "A dismissal that takes a month to apply is not
            // one."
            asSuperAdmin();
            UUID staff = TestIdentities.account(jdbc, "leaver");
            sessions.issue(staff, "their-phone", "Phone", "10.0.0.9");
            assertThat(liveSessions(staff)).isEqualTo(1);

            users.disable(TestIdentities.MAIN_ORGANIZATION, staff);

            assertThat(liveSessions(staff))
                    .as("every session must be revoked in the same operation")
                    .isZero();
        }

        @Test
        @DisplayName("changing a password ends its sessions too")
        void changingPasswordEndsSessions() {
            // A password change after a suspected compromise is worthless if the attacker's
            // existing refresh token keeps rotating.
            asSuperAdmin();
            UUID staff = TestIdentities.account(jdbc, "compromised");
            sessions.issue(staff, "attacker-device", "Phone", "10.0.0.9");

            users.changePassword(TestIdentities.MAIN_ORGANIZATION, staff, "a-fresh-password");

            assertThat(liveSessions(staff)).isZero();
        }

        private int liveSessions(UUID accountId) {
            return jdbc.queryForObject("""
                    SELECT count(*) FROM identity.refresh_token
                    WHERE account_id = ? AND revoked_at IS NULL
                    """, Integer.class, accountId);
        }
    }

    // ---------------------------------------------------------------- scope on assignment

    @Nested
    @DisplayName("assigning a role")
    class AssignmentScope {

        @Test
        @DisplayName("is refused at a branch the actor holds no authority over")
        void isRefusedOutsideTheActorsScope() {
            // Mandatory test 6, for this module's own write path. AuthorizationIT proves the
            // engine refuses an unheld scope; nothing proved that this service asks it about the
            // scope of the *grant* rather than about ROLE_ASSIGN in general.
            UUID mine = branchIn(TestIdentities.MAIN_ORGANIZATION, "MINE");
            UUID theirs = branchIn(TestIdentities.MAIN_ORGANIZATION, "THEIRS");

            UUID actor = TestIdentities.account(jdbc, "branchadmin");
            TestIdentities.assign(jdbc, actor,
                    TestIdentities.role(jdbc, "BASSIGN", "Branch Assigner",
                            IdentityPermission.ROLE_ASSIGN.code()),
                    "BRANCH", mine);
            authenticateAs(actor);

            UUID target = TestIdentities.account(jdbc, "target");
            UUID role = TestIdentities.role(jdbc, "PLAIN", "Plain", "ORGANIZATION.READ");

            assertThatThrownBy(() -> assignments.assign(
                    new AssignRoleCommand(target, role, ScopeRef.branch(theirs))))
                    .isInstanceOf(DomainException.class)
                    .extracting(IdentityRulesIT::codeOf)
                    .isEqualTo(CommonError.FORBIDDEN);

            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM identity.role_assignment WHERE scope_id = ?
                    """, Integer.class, theirs)).isZero();
        }
    }
}
