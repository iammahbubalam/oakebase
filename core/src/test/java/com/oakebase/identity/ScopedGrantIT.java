package com.oakebase.identity;

import com.oakebase.identity.internal.error.IdentityError;
import com.oakebase.identity.internal.permission.IdentityPermission;
import com.oakebase.identity.internal.service.RoleAssignmentService;
import com.oakebase.identity.internal.service.command.AssignRoleCommand;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.error.ErrorCode;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.PrincipalResolver;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.TestPermissions;
import com.oakebase.support.UniqueCode;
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
 * A grant happens somewhere, and the "you cannot give what you do not have" rule has to be asked
 * about that somewhere.
 *
 * <p>{@link com.oakebase.identity.internal.domain.PrivilegeRules} used to answer it
 * with a flat {@code actor.permissionCodes().containsAll(requested)}. That set is documented as
 * "every distinct permission code held, <em>in any scope</em>", so the check enforced "you cannot
 * grant a permission you do not hold somewhere" while reading as "…that you do not hold". An actor
 * with {@code ROLE_ASSIGN} across the organization and one business permission at their own branch
 * could hand that permission out at every other branch — a power they did not have there and could
 * not use themselves.
 *
 * <p>{@code PrivilegeEscalationIT} could not catch it: it only ever assigns at the same branch the
 * actor holds, so scope never varies and a scope-blind implementation passes every case.
 */
@DisplayName("scoped grant")
class ScopedGrantIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private RoleAssignmentService assignments;

    @Autowired
    private AuthorizationService authorization;

    @Autowired
    private List<PrincipalResolver> resolvers;

    private UUID myBranch;
    private UUID theirBranch;
    private UUID actor;
    private UUID target;
    private UUID roleCarryingGamma;

    @BeforeEach
    void setUp() {
        myBranch = branch("MINE");
        theirBranch = branch("THEIRS");

        actor = TestIdentities.account(jdbc, "granter");

        // ROLE_ASSIGN across the whole organization: the actor really may assign roles at both
        // branches. That is the point — the refusal below must come from the permission being
        // granted, not from the actor being unable to assign anything here.
        TestIdentities.assign(jdbc, actor,
                TestIdentities.role(jdbc, "ASSIGNER", "Assigner",
                        IdentityPermission.ROLE_ASSIGN.code()),
                "ORGANIZATION", TestIdentities.MAIN_ORGANIZATION);

        // TESTING.GAMMA at one branch only.
        roleCarryingGamma = TestIdentities.role(jdbc, "GAMMAROLE", "Gamma Role",
                TestPermissions.Code.GAMMA.code());
        TestIdentities.assign(jdbc, actor, roleCarryingGamma, "BRANCH", myBranch);

        target = TestIdentities.account(jdbc, "recipient");
        authenticateAs(actor);
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private UUID branch(String prefix) {
        return jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name)
                VALUES (?, ?, ?) RETURNING id
                """, UUID.class, TestIdentities.MAIN_ORGANIZATION,
                UniqueCode.of(prefix), prefix);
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

    // ---------------------------------------------------------------- the actor's real reach

    @Test
    @DisplayName("the actor holds the permission at their own branch and not at the other")
    void theActorsReachIsWhatTheTestAssumes() {
        // Asserted rather than assumed. If this ever stops holding, the refusal below could be
        // passing for a reason that has nothing to do with the rule under test.
        assertThat(authorization.hasCode(TestPermissions.Code.GAMMA.code(), ScopeRef.branch(myBranch)))
                .as("held at the actor's own branch").isTrue();
        assertThat(authorization.hasCode(TestPermissions.Code.GAMMA.code(), ScopeRef.branch(theirBranch)))
                .as("not held at the other branch").isFalse();
    }

    // ---------------------------------------------------------------- the rule

    @Test
    @DisplayName("cannot grant, at another branch, a permission held only at their own")
    void cannotGrantWhereTheActorDoesNotHoldIt() {
        assertThatThrownBy(() -> assignments.assign(new AssignRoleCommand(
                target, roleCarryingGamma, ScopeRef.branch(theirBranch))))
                .isInstanceOf(DomainException.class)
                .extracting(ScopedGrantIT::codeOf)
                .isEqualTo(IdentityError.ROLE_EXCEEDS_YOUR_PERMISSIONS);

        assertThat(assignmentCount(target, theirBranch))
                .as("nothing may have been written")
                .isZero();
    }

    @Test
    @DisplayName("the refusal does not name the permission that was missing")
    void theRefusalDoesNotLeakWhichPermissionIsMissing() {
        // Naming it would turn a refusal into a probe: an actor could map their own effective
        // permission set at any scope, one request at a time.
        assertThatThrownBy(() -> assignments.assign(new AssignRoleCommand(
                target, roleCarryingGamma, ScopeRef.branch(theirBranch))))
                .hasMessageNotContaining(TestPermissions.Code.GAMMA.code());
    }

    // ---------------------------------------------------------------- positive controls

    @Test
    @DisplayName("can still grant at the branch where they do hold it")
    void canGrantWhereTheActorHoldsIt() {
        assertThatCode(() -> assignments.assign(new AssignRoleCommand(
                target, roleCarryingGamma, ScopeRef.branch(myBranch))))
                .doesNotThrowAnyException();

        assertThat(assignmentCount(target, myBranch)).isEqualTo(1);
    }

    @Test
    @DisplayName("an organization-level grant still covers a branch inside it")
    void inheritanceStillApplies() {
        // Scope-awareness must not become scope-exactness. The actor holds ROLE_ASSIGN at the
        // organization, never at a branch, and assigning at a branch has to keep working — which
        // is why the check asks AuthorizationService rather than comparing scopes by hand.
        UUID organizationWide = TestIdentities.role(jdbc, "ORGGAMMA", "Org Gamma",
                TestPermissions.Code.GAMMA.code());
        TestIdentities.assign(jdbc, actor, organizationWide,
                "ORGANIZATION", TestIdentities.MAIN_ORGANIZATION);
        authenticateAs(actor);

        assertThatCode(() -> assignments.assign(new AssignRoleCommand(
                target, roleCarryingGamma, ScopeRef.branch(theirBranch))))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("a super admin is still unrestricted")
    void superAdminBypasses() {
        UUID owner = TestIdentities.account(jdbc, "owner");
        TestIdentities.assign(jdbc, owner, TestIdentities.superAdminRole(jdbc),
                "ORGANIZATION", TestIdentities.MAIN_ORGANIZATION);
        authenticateAs(owner);

        assertThatCode(() -> assignments.assign(new AssignRoleCommand(
                target, roleCarryingGamma, ScopeRef.branch(theirBranch))))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("holding the permission nowhere is still a plain refusal")
    void noPermissionAtAllIsStillRefused() {
        UUID stranger = TestIdentities.account(jdbc, "stranger");
        TestIdentities.assign(jdbc, stranger,
                TestIdentities.role(jdbc, "ONLYASSIGN", "Only Assign",
                        IdentityPermission.ROLE_ASSIGN.code()),
                "ORGANIZATION", TestIdentities.MAIN_ORGANIZATION);
        authenticateAs(stranger);

        assertThatThrownBy(() -> assignments.assign(new AssignRoleCommand(
                target, roleCarryingGamma, ScopeRef.branch(myBranch))))
                .extracting(ScopedGrantIT::codeOf)
                .isIn(IdentityError.ROLE_EXCEEDS_YOUR_PERMISSIONS, CommonError.FORBIDDEN);
    }

    private int assignmentCount(UUID accountId, UUID scopeId) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM identity.role_assignment
                WHERE account_id = ? AND scope_id = ?
                """, Integer.class, accountId, scopeId);
    }
}
