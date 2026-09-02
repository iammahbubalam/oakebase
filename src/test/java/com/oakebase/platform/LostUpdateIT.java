package com.oakebase.platform;

import com.oakebase.identity.internal.service.RoleService;
import com.oakebase.identity.internal.service.command.SaveRoleCommand;
import com.oakebase.organization.internal.service.BranchService;
import com.oakebase.organization.internal.service.command.CreateBranchCommand;
import com.oakebase.organization.internal.service.command.UpdateBranchCommand;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.PrincipalResolver;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.shared.Code;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The {@code If-Match} precondition, tested as the race it exists to prevent.
 *
 * <p>Every {@code PUT} in this codebase used to read the record in one transaction to compare the
 * caller's {@code If-Match} version, then call a service that opened a <em>second</em> transaction
 * and loaded the row again:
 *
 * <pre>{@code
 * ETag.verify(ifMatch, branches.getById(id).version());   // committed and gone
 * branches.update(id, command);                            // fresh transaction, fresh load
 * }</pre>
 *
 * <p>Nothing carried the verified number into the writing transaction, so {@code @Version} compared
 * the row against the copy that transaction had just read and could never conflict. Two
 * administrators editing one record inside that window both succeeded and the later write silently
 * discarded the earlier one. On a role that is a permission grant disappearing with nothing to
 * notice — which is why the controller comment called it "the one place where last-write-wins is
 * least acceptable".
 *
 * <p>The existing {@code IdentityApiIT.refusesStaleUpdate} could not catch this: it sends
 * {@code "999"} against a version read in the same instant, so it proves the header is parsed and
 * compared, never that the comparison is still true when the write happens. <strong>The tests here
 * interleave a real competing commit between the read and the write</strong> — which is the only
 * shape that can tell the two implementations apart.
 */
@DisplayName("lost update")
class LostUpdateIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private BranchService branches;

    @Autowired
    private RoleService roles;

    @Autowired
    private List<PrincipalResolver> resolvers;

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateAsSuperAdmin() {
        UUID accountId = TestIdentities.account(jdbc, "raceadmin");
        TestIdentities.assign(jdbc, accountId, TestIdentities.superAdminRole(jdbc),
                "ORGANIZATION", TestIdentities.MAIN_ORGANIZATION);

        CurrentUser user = resolvers.stream()
                .filter(resolver -> resolver.type() == PrincipalType.STAFF)
                .findFirst().orElseThrow()
                .resolve(accountId).orElseThrow();

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    // ---------------------------------------------------------------- branch

    @Test
    @DisplayName("a branch edit built from a superseded version is refused, not silently applied")
    void branchUpdateFromASupersededVersionIsRefused() {
        authenticateAsSuperAdmin();

        UUID branchId = branches.create(new CreateBranchCommand(
                TestIdentities.MAIN_ORGANIZATION, Code.of("R" + (System.nanoTime() % 100000000L)),
                "Original", null, null, null)).id();

        // What the controller reads to build the ETag it hands the client.
        long versionTheClientSaw = branches.getById(branchId).version();

        // Someone else commits first. Raw SQL on purpose: building this through the service under
        // test would let a bug in that service agree with the same bug in the fixture.
        jdbc.update("UPDATE organization.branch SET name = ?, version = version + 1 WHERE id = ?",
                "Written by the other administrator", branchId);

        assertThatThrownBy(() -> branches.update(branchId, versionTheClientSaw,
                new UpdateBranchCommand("Written by us", null, null, null)))
                .isInstanceOf(DomainException.class)
                .extracting(thrown -> ((DomainException) thrown).errorCode())
                .isEqualTo(CommonError.VERSION_CONFLICT);

        // The point of the test: the earlier write survived.
        assertThat(jdbc.queryForObject(
                "SELECT name FROM organization.branch WHERE id = ?", String.class, branchId))
                .as("the competing edit must still be there; overwriting it is the defect")
                .isEqualTo("Written by the other administrator");
    }

    @Test
    @DisplayName("a branch edit built from the current version still succeeds")
    void branchUpdateFromTheCurrentVersionSucceeds() {
        authenticateAsSuperAdmin();

        UUID branchId = branches.create(new CreateBranchCommand(
                TestIdentities.MAIN_ORGANIZATION, Code.of("R" + (System.nanoTime() % 100000000L)),
                "Original", null, null, null)).id();

        long current = branches.getById(branchId).version();

        // Without this the test above would also pass against an implementation that refuses
        // every write, which would assert nothing about the version at all.
        assertThat(branches.update(branchId, current,
                new UpdateBranchCommand("Renamed", null, null, null)).name())
                .isEqualTo("Renamed");
    }

    // ---------------------------------------------------------------- role

    @Test
    @DisplayName("a role edit built from a superseded version cannot discard the other grant")
    void roleUpdateFromASupersededVersionIsRefused() {
        authenticateAsSuperAdmin();

        String code = "R" + (System.nanoTime() % 100000000L);
        UUID roleId = roles.create(TestIdentities.MAIN_ORGANIZATION, new SaveRoleCommand(
                code, "Race Role", null, Set.of("ORGANIZATION.READ")));

        long versionTheClientSaw = roles.get(TestIdentities.MAIN_ORGANIZATION, roleId).getVersion();

        // The other administrator grants BRANCH_READ and commits.
        jdbc.update("UPDATE identity.role SET version = version + 1 WHERE id = ?", roleId);
        jdbc.update("""
                INSERT INTO identity.role_permission (role_id, permission_code)
                VALUES (?, 'ORGANIZATION.BRANCH_READ')
                """, roleId);

        // Our edit names only ORGANIZATION.READ. Applied, it would strip the grant just made.
        assertThatThrownBy(() -> roles.update(TestIdentities.MAIN_ORGANIZATION, roleId,
                versionTheClientSaw,
                new SaveRoleCommand(code, "Race Role", null, Set.of("ORGANIZATION.READ"))))
                .isInstanceOf(DomainException.class)
                .extracting(thrown -> ((DomainException) thrown).errorCode())
                .isEqualTo(CommonError.VERSION_CONFLICT);

        assertThat(jdbc.queryForList("""
                SELECT permission_code FROM identity.role_permission WHERE role_id = ?
                """, String.class, roleId))
                .as("the permission the other administrator granted must survive")
                .contains("ORGANIZATION.BRANCH_READ");
    }
}
