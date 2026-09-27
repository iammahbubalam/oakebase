package com.oakebase.organization;

import com.oakebase.organization.internal.permission.OrganizationPermission;
import com.oakebase.organization.internal.service.BranchService;
import com.oakebase.organization.internal.service.WarehouseService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.PrincipalResolver;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code BranchService.listFor} and {@code WarehouseService.listFor} filter per row against
 * {@code authorization.has(..., ScopeRef.branch/warehouse(id))}. For a caller who does <em>not</em>
 * hold the grant at the organization, that fell through to
 * {@code AuthorizationServiceImpl.ancestorsOf} — a database read resolving each row's owning
 * organization — even though every row in the result already belongs to the one organization the
 * method was called with. Ten rows, eleven queries, measured before this fix. Both services now
 * check the organization-wide grant once and skip ancestor resolution entirely on the per-row
 * fallback, since the only possible ancestor is already known.
 */
@DisplayName("branch/warehouse list query count")
class ListScopeQueryCountIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private BranchService branches;

    @Autowired
    private WarehouseService warehouses;

    @Autowired
    private List<PrincipalResolver> resolvers;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private Statistics statistics() {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        return statistics;
    }

    private void authenticateAs(UUID accountId) {
        CurrentUser user = resolvers.stream()
                .filter(resolver -> resolver.type() == PrincipalType.STAFF)
                .findFirst().orElseThrow()
                .resolve(accountId).orElseThrow();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    private UUID branch(UUID org, String label) {
        return jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, ?)
                RETURNING id
                """, UUID.class, org, UniqueCode.of(label), "Branch " + label);
    }

    private UUID warehouse(UUID org, String label) {
        return jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name) VALUES (?, ?, ?)
                RETURNING id
                """, UUID.class, org, UniqueCode.of(label), "Warehouse " + label);
    }

    @Test
    @DisplayName("listing branches for an org-wide admin costs one query, however many branches exist")
    void branchListingIsBoundedForOrgWideAdmin() {
        UUID org = TestIdentities.organization(jdbc, "QCA");
        for (int i = 0; i < 10; i++) {
            branch(org, "B" + i);
        }

        UUID admin = TestIdentities.account(jdbc, "admin", org);
        TestIdentities.assign(jdbc, admin,
                TestIdentities.role(jdbc, "ADMIN", "Admin", org,
                        OrganizationPermission.BRANCH_READ.code()),
                "ORGANIZATION", org);
        authenticateAs(admin);

        statistics().clear();
        List<?> result = branches.listFor(org);

        assertThat(result).hasSize(10);
        assertThat(statistics().getPrepareStatementCount())
                .as("must not grow with the number of branches — see ResolverQueryCountIT for the "
                        + "same discipline applied to permission resolution")
                .isEqualTo(1);
    }

    @Test
    @DisplayName("listing warehouses for an org-wide admin costs one query, however many warehouses exist")
    void warehouseListingIsBoundedForOrgWideAdmin() {
        UUID org = TestIdentities.organization(jdbc, "QCB");
        for (int i = 0; i < 10; i++) {
            warehouse(org, "W" + i);
        }

        UUID admin = TestIdentities.account(jdbc, "admin", org);
        TestIdentities.assign(jdbc, admin,
                TestIdentities.role(jdbc, "ADMIN", "Admin", org,
                        OrganizationPermission.WAREHOUSE_READ.code()),
                "ORGANIZATION", org);
        authenticateAs(admin);

        statistics().clear();
        List<?> result = warehouses.listFor(org);

        assertThat(result).hasSize(10);
        assertThat(statistics().getPrepareStatementCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("a branch-scoped caller still sees only their own branch, with no extra queries")
    void branchScopedCallerStillFiltersCorrectly() {
        UUID org = TestIdentities.organization(jdbc, "QCC");
        UUID mine = branch(org, "MINE");
        branch(org, "THEIRS");

        UUID staff = TestIdentities.account(jdbc, "staff", org);
        TestIdentities.assign(jdbc, staff,
                TestIdentities.role(jdbc, "STAFF", "Staff", org,
                        OrganizationPermission.BRANCH_READ.code()),
                "BRANCH", mine);
        authenticateAs(staff);

        statistics().clear();
        List<?> result = branches.listFor(org);

        assertThat(result).hasSize(1);
        // The org-wide check misses, but costs nothing to miss: ScopeRef.organization(...) has no
        // ancestors to resolve (AuthorizationServiceImpl.ancestorsOf returns List.of() for
        // ORGANIZATION scope without touching the database), so only findByOrganization queries.
        // The per-row filter costs nothing further — CurrentUser.holds reads the grant set already
        // loaded for the request.
        assertThat(statistics().getPrepareStatementCount()).isEqualTo(1);
    }
}
