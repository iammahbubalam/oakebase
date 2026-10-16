package com.oakebase.organization;

import com.oakebase.organization.api.query.LocationReachQuery;
import com.oakebase.organization.api.view.LocationReach;
import com.oakebase.organization.internal.permission.OrganizationPermission;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.PrincipalResolver;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * <strong>Reach must equal has.</strong> A list asks {@link LocationReachQuery} once ("which locations can
 * this caller see?") while a detail endpoint asks {@code AuthorizationService.has} per location. They are two
 * implementations of one rule - SQL in one, Java over {@code ScopeHierarchy} in the other - and if they ever
 * drift the failure is a leak (the list shows what the detail hides) or a phantom empty page (the detail
 * opens what the list will not show).
 *
 * <p>So this builds random trees of org units and locations, with random org-unit assignments (some
 * locations name their own org unit, most inherit one), gives a user random grants at the organization, org
 * unit and location levels, and checks that every location in the tree is reachable exactly when
 * {@code has} says it is. The seeds are fixed, so a failure reproduces.
 */
@DisplayName("location reach equals authorization.has")
class ReachEqualsHasIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private LocationReachQuery reachQuery;

    @Autowired
    private AuthorizationService authorization;

    @Autowired
    private List<PrincipalResolver> resolvers;

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("agrees on 40 random trees with random grants")
    void agreesOnRandomTrees() {
        for (long seed = 1; seed <= 40; seed++) {
            verify(seed);
        }
    }

    private void verify(long seed) {
        Random random = new Random(seed);
        UUID organization = TestIdentities.organization(jdbc, "RE");

        List<UUID> units = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            UUID parent = units.isEmpty() || random.nextInt(10) < 3 ? null : units.get(random.nextInt(units.size()));
            units.add(TestIdentities.orgUnit(jdbc, organization, "U", parent));
        }
        List<UUID> locations = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            UUID parent = locations.isEmpty() || random.nextInt(10) < 3 ? null
                    : locations.get(random.nextInt(locations.size()));
            UUID unit = random.nextInt(10) < 4 ? units.get(random.nextInt(units.size())) : null;
            locations.add(TestIdentities.location(jdbc, organization, "L", parent, unit, "STORE"));
        }

        UUID account = TestIdentities.account(jdbc, "reach", organization);
        UUID role = TestIdentities.role(jdbc, "RR", "Reader", organization,
                OrganizationPermission.LOCATION_READ.code());
        int grants = 1 + random.nextInt(4);
        Set<String> granted = new HashSet<>();
        for (int i = 0; i < grants; i++) {
            int pick = random.nextInt(20);
            String type;
            UUID id;
            if (pick == 0) {
                type = "ORGANIZATION";
                id = organization;
            } else if (pick < 10) {
                type = "ORG_UNIT";
                id = units.get(random.nextInt(units.size()));
            } else {
                type = "LOCATION";
                id = locations.get(random.nextInt(locations.size()));
            }
            if (granted.add(type + id)) {
                TestIdentities.assign(jdbc, account, role, type, id);
            }
        }

        CurrentUser user = resolvers.stream()
                .filter(resolver -> resolver.type() == PrincipalType.STAFF)
                .findFirst().orElseThrow()
                .resolve(account).orElseThrow();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));

        LocationReach reach = reachQuery.within(organization,
                user.scopesHolding(List.of(OrganizationPermission.LOCATION_READ)));

        for (UUID location : locations) {
            boolean has = authorization.has(OrganizationPermission.LOCATION_READ, ScopeRef.location(location));
            assertThat(reach.contains(location))
                    .as("seed %d, location %s, grants %s: reach says %s, has says %s",
                            seed, location, granted, reach.contains(location), has)
                    .isEqualTo(has);
        }
    }
}
