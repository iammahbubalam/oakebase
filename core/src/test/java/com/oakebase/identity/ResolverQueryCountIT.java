package com.oakebase.identity;

import com.oakebase.platform.api.security.PrincipalResolver;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.TestPermissions;
import com.oakebase.support.UniqueCode;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * How many queries one authenticated request costs.
 *
 * <p>{@code IdentityPrincipalResolver} runs on <em>every</em> authenticated request, so its query
 * count is multiplied by the whole traffic of the system. A count that grows with the number of
 * roles a user holds is an N+1: invisible on a developer's two-role account and quietly linear in
 * production.
 */
@DisplayName("resolver query count")
class ResolverQueryCountIT extends AbstractIntegrationTest {

    @Autowired
    private List<PrincipalResolver> resolvers;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private Statistics statistics() {
        return entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    }

    private UUID accountWithRoles(int roleCount) {
        UUID accountId = TestIdentities.account(jdbc, "perf");
        UUID organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Org') RETURNING id
                """, UUID.class, UniqueCode.of("O"));

        for (int i = 0; i < roleCount; i++) {
            UUID role = TestIdentities.role(jdbc, "PERF", "Perf Role",
                    TestPermissions.Code.ALPHA.code(), TestPermissions.Code.BETA.code());
            TestIdentities.assign(jdbc, accountId, role, "ORGANIZATION", organization);
        }
        return accountId;
    }

    private long queriesToResolve(UUID accountId) {
        Statistics statistics = statistics();
        statistics.setStatisticsEnabled(true);
        statistics.clear();

        resolvers.stream().filter(r -> r.type() == PrincipalType.STAFF).findFirst().orElseThrow()
                .resolve(accountId);

        return statistics.getPrepareStatementCount();
    }

    @Test
    @DisplayName("resolving a principal costs the same number of queries regardless of role count")
    void doesNotGrowWithRoleCount() {
        long forOne = queriesToResolve(accountWithRoles(1));
        long forTen = queriesToResolve(accountWithRoles(10));

        System.out.println("### queries: 1 role = " + forOne + ", 10 roles = " + forTen);

        assertThat(forTen)
                .as("query count grew with role count — this runs on every authenticated request, "
                        + "so a per-role query is multiplied by the entire traffic of the system")
                .isEqualTo(forOne);
    }
}
