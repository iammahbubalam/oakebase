package com.oakebase.organization;

import com.oakebase.organization.api.query.LocationQuery;
import com.oakebase.organization.internal.permission.OrganizationPermission;
import com.oakebase.organization.internal.service.LocationService;
import com.oakebase.organization.internal.service.OrgUnitService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.PrincipalResolver;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.ScopeHierarchy;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.StatementCount;
import com.oakebase.support.TestIdentities;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Measured, not assumed (guide §6.2, DoD §5): the cost of reading locations must not grow with how many there
 * are. A list is one reach query, one load with capabilities, one lookup of type words and one of effective
 * org units - four statements for 3 locations or 300. And the authorization path - {@code ancestorsOf} on
 * every request for a caller whose grant is above the thing - is a single statement however deep the tree.
 */
@DisplayName("location query counts")
class LocationQueryCountIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private LocationService locationService;

    @Autowired
    private OrgUnitService orgUnitService;

    @Autowired
    private LocationQuery locationQuery;

    @Autowired
    private ScopeHierarchy hierarchy;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private List<PrincipalResolver> resolvers;

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateWith(UUID organization, String scopeType, UUID scopeId) {
        UUID account = TestIdentities.account(jdbc, "qc", organization);
        UUID role = TestIdentities.role(jdbc, "QC", "Reader", organization, OrganizationPermission.LOCATION_READ.code());
        TestIdentities.assign(jdbc, account, role, scopeType, scopeId);
        CurrentUser user = resolvers.stream().filter(resolver -> resolver.type() == PrincipalType.STAFF)
                .findFirst().orElseThrow().resolve(account).orElseThrow();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    /** A caller whose only grant is a permission unrelated to structure, at one place - plan 29's "acts there". */
    private void authenticateActing(UUID organization, String scopeType, UUID scopeId) {
        UUID account = TestIdentities.account(jdbc, "qa", organization);
        UUID role = TestIdentities.role(jdbc, "QA", "Seller", organization, "SALES.READ");
        TestIdentities.assign(jdbc, account, role, scopeType, scopeId);
        CurrentUser user = resolvers.stream().filter(resolver -> resolver.type() == PrincipalType.STAFF)
                .findFirst().orElseThrow().resolve(account).orElseThrow();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    private UUID companyWithLocations(int count, UUID unit) {
        UUID organization = TestIdentities.organization(jdbc, "QO");
        UUID parent = null;
        for (int i = 0; i < count; i++) {
            UUID location = TestIdentities.location(jdbc, organization, "Q", i % 3 == 0 ? null : parent,
                    i == 0 ? unit : null, "STORE", "HOLD_STOCK", "SELL");
            parent = location;
        }
        return organization;
    }

    @Test
    @DisplayName("a person who only acts at a place (no structure permission) pays the same statements to see 3 locations as 30, and 3 org units as 3")
    void visibilityCostIsFlatForSomeoneWhoOnlyActsThere() {
        UUID small = TestIdentities.organization(jdbc, "QS");
        UUID big = TestIdentities.organization(jdbc, "QB");
        UUID smallUnit = TestIdentities.orgUnit(jdbc, small, "U", null);
        UUID bigUnit = TestIdentities.orgUnit(jdbc, big, "U", null);
        UUID smallParent = TestIdentities.location(jdbc, small, "P", null, smallUnit, "STORE");
        UUID bigParent = TestIdentities.location(jdbc, big, "P", null, bigUnit, "STORE");
        for (int i = 0; i < 2; i++) {
            TestIdentities.location(jdbc, small, "S", smallParent, null, "STORE", "SELL");
        }
        for (int i = 0; i < 29; i++) {
            TestIdentities.location(jdbc, big, "B", bigParent, null, "STORE", "SELL");
        }

        // The big organization also has many org units the caller has nothing to do with: the cost must not follow them.
        for (int i = 0; i < 25; i++) {
            TestIdentities.orgUnit(jdbc, big, "X", null);
        }

        authenticateActing(small, "LOCATION", smallParent);
        var fewLocations = StatementCount.of(entityManagerFactory,
                () -> locationService.listFor(small, null, null, null, null, null));
        var fewUnits = StatementCount.of(entityManagerFactory, () -> orgUnitService.listFor(small));
        authenticateActing(big, "LOCATION", bigParent);
        var manyLocations = StatementCount.of(entityManagerFactory,
                () -> locationService.listFor(big, null, null, null, null, null));
        var manyUnits = StatementCount.of(entityManagerFactory, () -> orgUnitService.listFor(big));

        assertThat(fewLocations.result()).hasSize(3);
        assertThat(manyLocations.result()).hasSize(30);
        // Flat, and no more than a plain reader pays (reach, load, type words, effective units): 4.
        assertThat(manyLocations.statements()).isEqualTo(fewLocations.statements()).isLessThanOrEqualTo(4);
        assertThat(fewUnits.result()).hasSize(1);
        assertThat(manyUnits.result()).hasSize(1);
        assertThat(manyUnits.statements()).isEqualTo(fewUnits.statements());
    }

    @Test
    @DisplayName("someone who only acts at an org unit pays the same statements to see 3 places as 30 - for locations and for org units")
    void visibilityCostIsFlatForAnOrgUnitGrant() {
        UUID small = TestIdentities.organization(jdbc, "QS");
        UUID big = TestIdentities.organization(jdbc, "QB");
        UUID smallUnit = TestIdentities.orgUnit(jdbc, small, "U", null);
        UUID bigUnit = TestIdentities.orgUnit(jdbc, big, "U", null);
        UUID smallParent = TestIdentities.location(jdbc, small, "P", null, smallUnit, "STORE");
        UUID bigParent = TestIdentities.location(jdbc, big, "P", null, bigUnit, "STORE");
        for (int i = 0; i < 2; i++) {
            TestIdentities.location(jdbc, small, "S", smallParent, null, "STORE", "SELL");
        }
        for (int i = 0; i < 29; i++) {
            TestIdentities.location(jdbc, big, "B", bigParent, null, "STORE", "SELL");
        }

        authenticateActing(small, "ORG_UNIT", smallUnit);
        var fewLocations = StatementCount.of(entityManagerFactory,
                () -> locationService.listFor(small, null, null, null, null, null));
        var fewUnits = StatementCount.of(entityManagerFactory, () -> orgUnitService.listFor(small));
        authenticateActing(big, "ORG_UNIT", bigUnit);
        var manyLocations = StatementCount.of(entityManagerFactory,
                () -> locationService.listFor(big, null, null, null, null, null));
        var manyUnits = StatementCount.of(entityManagerFactory, () -> orgUnitService.listFor(big));

        assertThat(fewLocations.result()).hasSize(3);
        assertThat(manyLocations.result()).hasSize(30);
        assertThat(manyLocations.statements()).isEqualTo(fewLocations.statements());
        assertThat(fewUnits.result()).hasSize(1);
        assertThat(manyUnits.result()).hasSize(1);
        assertThat(manyUnits.statements()).isEqualTo(fewUnits.statements());
    }

    @Test
    @DisplayName("an organization-wide reader pays the same statements for 3 locations as for 30")
    void listCostIsFlatForAnOrganizationReader() {
        UUID small = TestIdentities.organization(jdbc, "QS");
        UUID big = TestIdentities.organization(jdbc, "QB");
        for (int i = 0; i < 3; i++) {
            TestIdentities.location(jdbc, small, "S", null, null, "STORE", "SELL", "HOLD_STOCK");
        }
        for (int i = 0; i < 30; i++) {
            TestIdentities.location(jdbc, big, "B", null, null, "STORE", "SELL", "HOLD_STOCK");
        }

        authenticateWith(small, "ORGANIZATION", small);
        var few = StatementCount.of(entityManagerFactory,
                () -> locationService.listFor(small, null, null, null, null, null));
        authenticateWith(big, "ORGANIZATION", big);
        var many = StatementCount.of(entityManagerFactory,
                () -> locationService.listFor(big, null, null, null, null, null));

        assertThat(few.result()).hasSize(3);
        assertThat(many.result()).hasSize(30);
        assertThat(many.statements()).isEqualTo(few.statements());
        assertThat(many.statements()).isLessThanOrEqualTo(4);
    }

    @Test
    @DisplayName("an org-unit-scoped reader pays the same statements for 3 locations as for 30")
    void listCostIsFlatForAScopedReader() {
        UUID smallUnit;
        UUID bigUnit;
        UUID small = TestIdentities.organization(jdbc, "QS");
        UUID big = TestIdentities.organization(jdbc, "QB");
        smallUnit = TestIdentities.orgUnit(jdbc, small, "U", null);
        bigUnit = TestIdentities.orgUnit(jdbc, big, "U", null);
        UUID smallParent = TestIdentities.location(jdbc, small, "P", null, smallUnit, "STORE");
        UUID bigParent = TestIdentities.location(jdbc, big, "P", null, bigUnit, "STORE");
        for (int i = 0; i < 2; i++) {
            TestIdentities.location(jdbc, small, "S", smallParent, null, "STORE", "SELL");
        }
        for (int i = 0; i < 29; i++) {
            TestIdentities.location(jdbc, big, "B", bigParent, null, "STORE", "SELL");
        }

        authenticateWith(small, "ORG_UNIT", smallUnit);
        var few = StatementCount.of(entityManagerFactory,
                () -> locationService.listFor(small, null, null, null, null, null));
        authenticateWith(big, "ORG_UNIT", bigUnit);
        var many = StatementCount.of(entityManagerFactory,
                () -> locationService.listFor(big, null, null, null, null, null));

        assertThat(few.result()).hasSize(3);
        assertThat(many.result()).hasSize(30);
        assertThat(many.statements()).isEqualTo(few.statements());
    }

    @Test
    @DisplayName("resolving what contains a location is one statement, however deep the location sits")
    void ancestorsAreOneStatement() {
        UUID organization = TestIdentities.organization(jdbc, "QD");
        UUID region = TestIdentities.orgUnit(jdbc, organization, "R", null);
        UUID area = TestIdentities.orgUnit(jdbc, organization, "A", region);
        List<UUID> chain = new ArrayList<>();
        UUID parent = null;
        for (int depth = 1; depth <= 10; depth++) {
            parent = TestIdentities.location(jdbc, organization, "L", parent, depth == 1 ? area : null, "STORE");
            chain.add(parent);
        }
        UUID deepest = chain.getLast();

        var shallow = StatementCount.of(entityManagerFactory,
                () -> hierarchy.ancestorsOf(ScopeRef.location(chain.getFirst())));
        var deep = StatementCount.of(entityManagerFactory, () -> hierarchy.ancestorsOf(ScopeRef.location(deepest)));

        assertThat(deep.result()).contains(ScopeRef.orgUnit(area), ScopeRef.orgUnit(region),
                ScopeRef.organization(organization), ScopeRef.location(chain.get(8)));
        assertThat(shallow.statements()).isEqualTo(1);
        assertThat(deep.statements()).isEqualTo(1);
    }

    @Test
    @DisplayName("findById with its capabilities and effective org unit costs the same for a leaf as for a deep location")
    void findByIdIsFlat() {
        UUID organization = companyWithLocations(10, null);
        UUID someLocation = jdbc.queryForObject(
                "SELECT id FROM organization.location WHERE organization_id = ? ORDER BY code LIMIT 1", UUID.class, organization);
        UUID anotherLocation = jdbc.queryForObject(
                "SELECT id FROM organization.location WHERE organization_id = ? ORDER BY code DESC LIMIT 1", UUID.class, organization);

        var first = StatementCount.of(entityManagerFactory, () -> locationQuery.findById(someLocation));
        var second = StatementCount.of(entityManagerFactory, () -> locationQuery.findById(anotherLocation));

        assertThat(first.statements()).isEqualTo(second.statements()).isLessThanOrEqualTo(3);
    }
}
