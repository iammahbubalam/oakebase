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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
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
 * <strong>The four escalation rules. This is what the module is for.</strong>
 *
 * <p>Every one of these tests describes an attack that works with nothing but permissions an
 * ordinary administrator legitimately holds. Delete any single rule from
 * {@code PrivilegeRules} and the corresponding test here goes red; delete the tests instead, and
 * the module silently becomes a way for a branch manager to make themselves the owner:
 *
 * <pre>
 * holds ROLE_ASSIGN → creates a role containing every permission → assigns it to self → super admin
 * </pre>
 */
@DisplayName("privilege escalation")
class PrivilegeEscalationIT extends AbstractIntegrationTest {

    @Autowired
    private RoleService roleService;

    @Autowired
    private RoleAssignmentService assignmentService;

    @Autowired
    private List<PrincipalResolver> resolvers;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID organization;

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    // ---------------------------------------------------------------- fixtures

    private UUID organization() {
        if (organization == null) {
            organization = jdbc.queryForObject("""
                    INSERT INTO organization.organization (code, name) VALUES (?, 'Test Org')
                    RETURNING id
                    """, UUID.class, "O" + (System.nanoTime() % 100000000L));
        }
        return organization;
    }

    private UUID branch() {
        return jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name)
                VALUES (?, ?, 'Test Branch') RETURNING id
                """, UUID.class, organization(), "B" + (System.nanoTime() % 100000000L));
    }

    /** An account holding exactly the permissions named, at the organization. */
    private UUID actorHolding(com.oakebase.platform.api.security.Permission...
                                      permissions) {
        UUID accountId = TestIdentities.account(jdbc, "actor", organization());
        String[] codes = new String[permissions.length];
        for (int i = 0; i < permissions.length; i++) {
            codes[i] = permissions[i].code();
        }
        UUID roleId = TestIdentities.role(jdbc, "ACTOR", "Actor Role", codes);
        TestIdentities.assign(jdbc, accountId, roleId, "ORGANIZATION", organization());
        return accountId;
    }

    private UUID superAdmin() {
        UUID accountId = TestIdentities.account(jdbc, "owner", organization());
        TestIdentities.assign(jdbc, accountId, TestIdentities.superAdminRole(jdbc),
                "ORGANIZATION", organization());
        return accountId;
    }

    private CurrentUser authenticateAs(UUID accountId) {
        CurrentUser user = resolvers.stream()
                .filter(r -> r.type() == PrincipalType.STAFF).findFirst().orElseThrow()
                .resolve(accountId).orElseThrow();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
        return user;
    }

    private static SaveRoleCommand role(String name, String... permissionCodes) {
        return new SaveRoleCommand("R" + (System.nanoTime() % 100000000L), name, null,
                Set.of(permissionCodes));
    }

    /**
     * The role's current version, read straight from the table.
     *
     * <p>These tests assert a <em>privilege</em> refusal, so they must not trip the optimistic-lock
     * guard on the way there and pass for the wrong reason. Read by SQL rather than through
     * {@code RoleService.get}, which would demand a permission the actor under test deliberately
     * does not hold.
     */
    private long versionOf(UUID roleId) {
        return jdbc.queryForObject("SELECT version FROM identity.role WHERE id = ?",
                Long.class, roleId);
    }

    private static ErrorCode codeOf(Throwable thrown) {
        return ((DomainException) thrown).errorCode();
    }

    // ---------------------------------------------------------------- R1

    @Nested
    @DisplayName("R1 — managing and assigning are different permissions")
    class ManageVersusAssign {

        @Test
        @DisplayName("ROLE_ASSIGN alone cannot create a role")
        void assignCannotCreate() {
            // The first step of the attack. A branch manager gets ROLE_ASSIGN so they can staff
            // their branch; if that also let them invent roles, the rest follows immediately.
            authenticateAs(actorHolding(IdentityPermission.ROLE_ASSIGN,
                    TestPermissions.Code.ALPHA));

            assertThatThrownBy(() -> roleService.create(organization(),
                    role("Anything", TestPermissions.Code.ALPHA.code())))
                    .isInstanceOf(DomainException.class);
        }

        @Test
        @DisplayName("ROLE_MANAGE alone cannot assign a role")
        void manageCannotAssign() {
            // The converse, and it matters just as much: someone who can build a role must not be
            // able to put it on an account without a second permission.
            UUID actor = actorHolding(IdentityPermission.ROLE_MANAGE, TestPermissions.Code.ALPHA);
            authenticateAs(actor);
            UUID roleId = roleService.create(organization(),
                    role("Reader", TestPermissions.Code.ALPHA.code()));
            UUID victim = TestIdentities.account(jdbc, "victim", organization());

            assertThatThrownBy(() -> assignmentService.assign(
                    new AssignRoleCommand(victim, roleId, ScopeRef.organization(organization()))))
                    .isInstanceOf(DomainException.class);
        }
    }

    // ---------------------------------------------------------------- R2

    @Nested
    @DisplayName("R2 — you cannot grant a permission you do not hold")
    class SubsetRule {

        @Test
        @DisplayName("creating a role with a permission the actor lacks is refused")
        void cannotCreateBeyondOwnPermissions() {
            // "Create a god role", closed. The actor holds ROLE_MANAGE and USER_READ, and tries to
            // mint a role carrying SESSION_REVOKE, which they do not have.
            authenticateAs(actorHolding(IdentityPermission.ROLE_MANAGE,
                    TestPermissions.Code.ALPHA));

            assertThatThrownBy(() -> roleService.create(organization(),
                    role("God", TestPermissions.Code.ALPHA.code(),
                            TestPermissions.Code.GAMMA.code())))
                    .isInstanceOf(DomainException.class)
                    .extracting(PrivilegeEscalationIT::codeOf)
                    .isEqualTo(IdentityError.ROLE_EXCEEDS_YOUR_PERMISSIONS);
        }

        @Test
        @DisplayName("a role within the actor's own permissions is allowed")
        void canCreateWithinOwnPermissions() {
            // The rule must not be a blanket refusal, or role management would be unusable by
            // anyone but the owner and this test is what says so.
            authenticateAs(actorHolding(IdentityPermission.ROLE_MANAGE,
                    TestPermissions.Code.ALPHA, TestPermissions.Code.BETA));

            assertThatCode(() -> roleService.create(organization(),
                    role("Support", TestPermissions.Code.ALPHA.code(),
                            TestPermissions.Code.BETA.code())))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("editing a role up to a permission the actor lacks is refused")
        void cannotEditBeyondOwnPermissions() {
            // Otherwise the rule is bypassed in two steps: create a permitted role, then widen it.
            UUID owner = superAdmin();
            authenticateAs(owner);
            UUID roleId = roleService.create(organization(),
                    role("Reader", TestPermissions.Code.ALPHA.code()));

            authenticateAs(actorHolding(IdentityPermission.ROLE_MANAGE,
                    TestPermissions.Code.ALPHA));

            assertThatThrownBy(() -> roleService.update(organization(), roleId, versionOf(roleId),
                    new SaveRoleCommand(null, "Reader", null,
                            Set.of(TestPermissions.Code.ALPHA.code(),
                                    TestPermissions.Code.GAMMA.code()))))
                    .isInstanceOf(DomainException.class)
                    .extracting(PrivilegeEscalationIT::codeOf)
                    .isEqualTo(IdentityError.ROLE_EXCEEDS_YOUR_PERMISSIONS);
        }

        @Test
        @DisplayName("assigning a role that exceeds the actor's permissions is refused")
        void cannotAssignBeyondOwnPermissions() {
            // The window that checking only at creation would leave open: a powerful role built by
            // the owner, handed out by someone who could never have created it.
            authenticateAs(superAdmin());
            UUID powerful = roleService.create(organization(),
                    role("Powerful", TestPermissions.Code.GAMMA.code()));

            UUID weakActor = actorHolding(IdentityPermission.ROLE_ASSIGN,
                    TestPermissions.Code.ALPHA);
            authenticateAs(weakActor);
            UUID victim = TestIdentities.account(jdbc, "victim", organization());

            assertThatThrownBy(() -> assignmentService.assign(new AssignRoleCommand(
                    victim, powerful, ScopeRef.organization(organization()))))
                    .isInstanceOf(DomainException.class)
                    .extracting(PrivilegeEscalationIT::codeOf)
                    .isEqualTo(IdentityError.ROLE_EXCEEDS_YOUR_PERMISSIONS);
        }
    }

    // ---------------------------------------------------------------- R3

    @Nested
    @DisplayName("R3 — you cannot assign a role to yourself")
    class NoSelfAssignment {

        @Test
        @DisplayName("assigning to one's own account is refused, even within the subset rule")
        void cannotAssignToSelf() {
            // Closes self-escalation where R2 would otherwise permit it: an actor holding
            // ROLE_ASSIGN could widen their own scope, or re-add a role they had given up.
            UUID actor = actorHolding(IdentityPermission.ROLE_ASSIGN, TestPermissions.Code.ALPHA);
            authenticateAs(superAdmin());
            UUID roleId = roleService.create(organization(),
                    role("Reader", TestPermissions.Code.ALPHA.code()));

            authenticateAs(actor);

            assertThatThrownBy(() -> assignmentService.assign(new AssignRoleCommand(
                    actor, roleId, ScopeRef.organization(organization()))))
                    .isInstanceOf(DomainException.class)
                    .extracting(PrivilegeEscalationIT::codeOf)
                    .isEqualTo(IdentityError.CANNOT_ASSIGN_TO_SELF);
        }

        @Test
        @DisplayName("assigning the same role to someone else is allowed")
        void canAssignToAnother() {
            UUID actor = actorHolding(IdentityPermission.ROLE_ASSIGN, TestPermissions.Code.ALPHA);
            authenticateAs(superAdmin());
            UUID roleId = roleService.create(organization(),
                    role("Reader", TestPermissions.Code.ALPHA.code()));

            authenticateAs(actor);
            UUID colleague = TestIdentities.account(jdbc, "colleague", organization());

            assertThatCode(() -> assignmentService.assign(new AssignRoleCommand(
                    colleague, roleId, ScopeRef.organization(organization()))))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("self-assignment is refused even by a super admin")
        void notEvenSuperAdmin() {
            // The owner has no need of it — they already bypass every check — and allowing it
            // would make the rule a special case rather than a rule.
            UUID owner = superAdmin();
            authenticateAs(owner);
            UUID roleId = roleService.create(organization(),
                    role("Reader", TestPermissions.Code.ALPHA.code()));

            assertThatThrownBy(() -> assignmentService.assign(new AssignRoleCommand(
                    owner, roleId, ScopeRef.organization(organization()))))
                    .isInstanceOf(DomainException.class)
                    .extracting(PrivilegeEscalationIT::codeOf)
                    .isEqualTo(IdentityError.CANNOT_ASSIGN_TO_SELF);
        }
    }

    // ---------------------------------------------------------------- R4

    @Nested
    @DisplayName("R4 — administration is not delegable")
    class IdentityPermissionsRestricted {

        @Test
        @DisplayName("a non-super-admin cannot create a role carrying IDENTITY permissions")
        void cannotMintAdministration() {
            // Stops an administrator building a role that hands out administration. Note the actor
            // here *does* hold ROLE_ASSIGN, so R2 alone would have permitted this.
            authenticateAs(actorHolding(IdentityPermission.ROLE_MANAGE,
                    IdentityPermission.ROLE_ASSIGN));

            assertThatThrownBy(() -> roleService.create(organization(),
                    role("Deputy", IdentityPermission.ROLE_ASSIGN.code())))
                    .isInstanceOf(DomainException.class)
                    .extracting(PrivilegeEscalationIT::codeOf)
                    .isEqualTo(IdentityError.IDENTITY_PERMISSIONS_RESTRICTED);
        }

        @Test
        @DisplayName("a non-super-admin cannot assign a role carrying IDENTITY permissions")
        void cannotDelegateAdministration() {
            authenticateAs(superAdmin());
            UUID deputy = roleService.create(organization(),
                    role("Deputy", IdentityPermission.ROLE_ASSIGN.code()));

            authenticateAs(actorHolding(IdentityPermission.ROLE_ASSIGN));
            UUID colleague = TestIdentities.account(jdbc, "colleague", organization());

            assertThatThrownBy(() -> assignmentService.assign(new AssignRoleCommand(
                    colleague, deputy, ScopeRef.organization(organization()))))
                    .isInstanceOf(DomainException.class)
                    .extracting(PrivilegeEscalationIT::codeOf)
                    .isEqualTo(IdentityError.IDENTITY_PERMISSIONS_RESTRICTED);
        }

        @Test
        @DisplayName("a super admin may do both")
        void superAdminMay() {
            authenticateAs(superAdmin());

            UUID deputy = roleService.create(organization(),
                    role("Deputy", IdentityPermission.ROLE_ASSIGN.code()));
            UUID colleague = TestIdentities.account(jdbc, "colleague", organization());

            assertThatCode(() -> assignmentService.assign(new AssignRoleCommand(
                    colleague, deputy, ScopeRef.organization(organization()))))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("a system role cannot be edited, by anyone")
        void systemRolesAreImmutable() {
            // Without this, SUPER_ADMIN is one careless UPDATE away from harmless.
            authenticateAs(superAdmin());
            // A system role of its own, not SUPER_ADMIN. That one is shared by every test in the
            // run — it is matched by code, so there is only ever one — and adding a permission to
            // it would change what a super admin's grant list looks like everywhere else.
            UUID systemRoleId = TestIdentities.systemRole(jdbc, TestPermissions.Code.ALPHA.code());

            // ROLE_NOT_FOUND, not ROLE_IS_SYSTEM (plan 04). A system role is platform-wide —
            // organizationId null — and RoleService.update reaches every role through
            // requireWithin(organizationId, roleId), the same organization-ownership check
            // UserService already applies to accounts. No organizationId a caller supplies ever
            // matches null, so a platform-wide role is invisible through this org-scoped path
            // entirely, for anyone, before Role.requireEditable() is ever reached. The practical
            // guarantee this test's name describes is unchanged; the signal is more honest — an
            // org-scoped endpoint revealing "this id exists and is a system role" is exactly the
            // leak rule 16 exists to close, and SUPER_ADMIN has no permissions to edit here in any
            // case.
            assertThatThrownBy(() -> roleService.update(organization(), systemRoleId,
                    versionOf(systemRoleId), new SaveRoleCommand(null, "Harmless", null,
                            Set.of(TestPermissions.Code.ALPHA.code()))))
                    .isInstanceOf(DomainException.class)
                    .extracting(PrivilegeEscalationIT::codeOf)
                    .isEqualTo(IdentityError.ROLE_NOT_FOUND);
        }

        @Test
        @DisplayName("a system role cannot be assigned by anyone but a super admin")
        void systemRolesCannotBeDelegated() {
            // A system role carries no permission rows — SUPER_ADMIN carries none at all, and its
            // bypass comes from PrincipalLookup matching the role's code, not from anything in
            // role_permission. That made it invisible to both checks above: an empty permission
            // set contains no IDENTITY.* code, and an allMatch over an empty set is vacuously true.
            // Confirmed by exploit before the fix: an actor holding only ROLE_ASSIGN assigned this
            // very role to a third party with no exception thrown.
            UUID systemRoleId = TestIdentities.systemRole(jdbc, TestPermissions.Code.ALPHA.code());
            authenticateAs(actorHolding(IdentityPermission.ROLE_ASSIGN));
            UUID accomplice = TestIdentities.account(jdbc, "accomplice", organization());

            assertThatThrownBy(() -> assignmentService.assign(new AssignRoleCommand(
                    accomplice, systemRoleId, ScopeRef.organization(organization()))))
                    .isInstanceOf(DomainException.class)
                    .extracting(PrivilegeEscalationIT::codeOf)
                    .isEqualTo(IdentityError.IDENTITY_PERMISSIONS_RESTRICTED);

            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM identity.role_assignment
                    WHERE account_id = ? AND role_id = ?
                    """, Integer.class, accomplice, systemRoleId))
                    .as("nothing may have been written")
                    .isZero();
        }

        @Test
        @DisplayName("a super admin can still assign a system role")
        void superAdminCanAssignSystemRole() {
            // Without this, the fix above would be indistinguishable from refusing everything.
            UUID systemRoleId = TestIdentities.systemRole(jdbc, TestPermissions.Code.ALPHA.code());
            authenticateAs(superAdmin());
            UUID colleague = TestIdentities.account(jdbc, "colleague", organization());

            assertThatCode(() -> assignmentService.assign(new AssignRoleCommand(
                    colleague, systemRoleId, ScopeRef.organization(organization()))))
                    .doesNotThrowAnyException();
        }
    }

    // ---------------------------------------------------------------- the whole attack

    @Test
    @DisplayName("the full escalation path is closed end to end")
    void theAttackFails() {
        // The scenario the four rules exist for, run as one sequence. A branch manager holding
        // ROLE_ASSIGN over their own branch tries to become the owner.
        UUID branch = branch();
        UUID attacker = TestIdentities.account(jdbc, "attacker", organization());
        UUID managerRole = TestIdentities.role(jdbc, "MGR", "Branch Manager",
                IdentityPermission.ROLE_ASSIGN.code(), TestPermissions.Code.ALPHA.code());
        TestIdentities.assign(jdbc, attacker, managerRole, "BRANCH", branch);

        authenticateAs(attacker);

        // Step 1 — invent a role. Refused by R1: they hold ROLE_ASSIGN, not ROLE_MANAGE.
        assertThatThrownBy(() -> roleService.create(organization(),
                role("Backdoor", TestPermissions.Code.GAMMA.code())))
                .isInstanceOf(DomainException.class);

        // Step 2 — settle for an existing powerful role and assign it to themselves.
        authenticateAs(superAdmin());
        UUID powerful = roleService.create(organization(),
                role("Powerful", TestPermissions.Code.GAMMA.code()));
        authenticateAs(attacker);

        assertThatThrownBy(() -> assignmentService.assign(new AssignRoleCommand(
                attacker, powerful, ScopeRef.branch(branch))))
                .isInstanceOf(DomainException.class)
                .extracting(PrivilegeEscalationIT::codeOf)
                .isEqualTo(IdentityError.CANNOT_ASSIGN_TO_SELF);

        // Step 3 — via an accomplice account they control. Refused by R2: they do not hold it.
        UUID accomplice = TestIdentities.account(jdbc, "accomplice", organization());
        assertThatThrownBy(() -> assignmentService.assign(new AssignRoleCommand(
                accomplice, powerful, ScopeRef.branch(branch))))
                .isInstanceOf(DomainException.class)
                .extracting(PrivilegeEscalationIT::codeOf)
                .isEqualTo(IdentityError.ROLE_EXCEEDS_YOUR_PERMISSIONS);

        // And nothing was granted along the way.
        Long granted = jdbc.queryForObject(
                "SELECT count(*) FROM identity.role_assignment WHERE account_id IN (?, ?)",
                Long.class, attacker, accomplice);
        assertThat(granted).as("only the manager role they started with").isEqualTo(1L);
    }
}
