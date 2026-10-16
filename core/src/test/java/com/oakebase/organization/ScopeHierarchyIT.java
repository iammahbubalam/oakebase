package com.oakebase.organization;

import com.oakebase.platform.api.security.ScopeHierarchy;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.security.ScopeType;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The cascade rule, against a real database.
 *
 * <p>This decides how far a grant reaches. Getting it wrong in either direction is a real failure:
 * too narrow and a manager cannot do their job, too wide and a store manager quietly controls the
 * central stock location. The unhappy paths matter as much as the happy one - every one of them must
 * narrow access, never widen it.
 *
 * <p>Seeded with raw SQL, so a bug in a service cannot make this pass by agreeing with it.
 */
@DisplayName("scope hierarchy")
class ScopeHierarchyIT extends AbstractIntegrationTest {

    @Autowired
    private ScopeHierarchy hierarchy;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID organization;

    @BeforeEach
    void seed() {
        organization = TestIdentities.organization(jdbc, "SH");
    }

    @Test
    @DisplayName("handles the structural scopes and nothing else")
    void handles() {
        assertThat(hierarchy.handles())
                .containsExactlyInAnyOrder(ScopeType.ORGANIZATION, ScopeType.ORG_UNIT, ScopeType.LOCATION);
    }

    @Test
    @DisplayName("an organization is contained by nothing - it is the outermost scope")
    void organizationHasNoAncestors() {
        assertThat(hierarchy.ancestorsOf(ScopeRef.organization(organization))).isEmpty();
        assertThat(hierarchy.ancestorsOf(ScopeRef.organization(UUID.randomUUID()))).isEmpty();
    }

    @Test
    @DisplayName("a null scope resolves to nothing rather than throwing")
    void nullScopeDenies() {
        // Reached on the authorization path. A 500 here would turn a denial into an outage.
        assertThat(hierarchy.ancestorsOf(null)).isEmpty();
    }

    @Test
    @DisplayName("the ancestor is the owning organization, never merely some organization")
    void ancestorIsTheOwner() {
        UUID other = TestIdentities.organization(jdbc, "SX");
        UUID store = TestIdentities.location(jdbc, organization, "S", null, null, "STORE");

        assertThat(hierarchy.ancestorsOf(ScopeRef.location(store))).doesNotContain(ScopeRef.organization(other));
    }

    // ---------------------------------------------------------------- core plan 25: locations and org units

    @Test
    @DisplayName("a top-level location with no org unit is contained by its organization alone")
    void locationAtTheTop() {
        UUID store = TestIdentities.location(jdbc, organization, "S", null, null, "STORE");

        assertThat(hierarchy.ancestorsOf(ScopeRef.location(store)))
                .containsExactly(ScopeRef.organization(organization));
    }

    @Test
    @DisplayName("a location is contained by its parent locations, its org unit chain and its organization")
    void locationAncestors() {
        UUID region = TestIdentities.orgUnit(jdbc, organization, "R", null);
        UUID area = TestIdentities.orgUnit(jdbc, organization, "A", region);
        UUID store = TestIdentities.location(jdbc, organization, "S", null, area, "STORE");
        UUID backRoom = TestIdentities.location(jdbc, organization, "B", store, null, "STOCK_ROOM");

        assertThat(hierarchy.ancestorsOf(ScopeRef.location(backRoom)))
                .containsExactlyInAnyOrder(ScopeRef.location(store), ScopeRef.orgUnit(area),
                        ScopeRef.orgUnit(region), ScopeRef.organization(organization));
    }

    @Test
    @DisplayName("a sub-location inherits the effective org unit of the nearest ancestor that has one")
    void effectiveOrgUnitIsInherited() {
        UUID north = TestIdentities.orgUnit(jdbc, organization, "N", null);
        UUID mall = TestIdentities.location(jdbc, organization, "M", null, north, "OFFICE");
        UUID floor = TestIdentities.location(jdbc, organization, "F", mall, null, "OFFICE");
        UUID shop = TestIdentities.location(jdbc, organization, "P", floor, null, "STORE");

        assertThat(hierarchy.ancestorsOf(ScopeRef.location(shop)))
                .contains(ScopeRef.orgUnit(north), ScopeRef.location(mall), ScopeRef.location(floor));
    }

    @Test
    @DisplayName("a sub-location with an org unit of its own is NOT under its parent's org unit")
    void ownOrgUnitOverridesTheInherited() {
        UUID north = TestIdentities.orgUnit(jdbc, organization, "N", null);
        UUID south = TestIdentities.orgUnit(jdbc, organization, "S", null);
        UUID mall = TestIdentities.location(jdbc, organization, "M", null, north, "OFFICE");
        UUID kiosk = TestIdentities.location(jdbc, organization, "K", mall, south, "STORE");

        assertThat(hierarchy.ancestorsOf(ScopeRef.location(kiosk)))
                .contains(ScopeRef.orgUnit(south), ScopeRef.location(mall))
                .doesNotContain(ScopeRef.orgUnit(north));
    }

    @Test
    @DisplayName("a location grant does not reach its parent or a sibling")
    void locationGrantDoesNotReachUpOrSideways() {
        UUID store = TestIdentities.location(jdbc, organization, "S", null, null, "STORE");
        UUID backRoom = TestIdentities.location(jdbc, organization, "B", store, null, "STOCK_ROOM");
        UUID otherStore = TestIdentities.location(jdbc, organization, "O", null, null, "STORE");

        assertThat(hierarchy.ancestorsOf(ScopeRef.location(store))).doesNotContain(ScopeRef.location(backRoom));
        assertThat(hierarchy.ancestorsOf(ScopeRef.location(otherStore))).doesNotContain(ScopeRef.location(store));
    }

    @Test
    @DisplayName("an org unit is contained by the org units above it and its organization")
    void orgUnitAncestors() {
        UUID region = TestIdentities.orgUnit(jdbc, organization, "R", null);
        UUID area = TestIdentities.orgUnit(jdbc, organization, "A", region);

        assertThat(hierarchy.ancestorsOf(ScopeRef.orgUnit(area)))
                .containsExactly(ScopeRef.orgUnit(region), ScopeRef.organization(organization));
        assertThat(hierarchy.ancestorsOf(ScopeRef.orgUnit(region)))
                .containsExactly(ScopeRef.organization(organization));
    }

    @Test
    @DisplayName("an unknown location or org unit resolves to nothing, and an archived one still resolves")
    void unknownDeniesArchivedResolves() {
        UUID store = TestIdentities.location(jdbc, organization, "S", null, null, "STORE");

        assertThat(hierarchy.ancestorsOf(ScopeRef.location(UUID.randomUUID()))).isEmpty();
        assertThat(hierarchy.ancestorsOf(ScopeRef.orgUnit(UUID.randomUUID()))).isEmpty();

        jdbc.update("UPDATE organization.location SET status = 'ARCHIVED' WHERE id = ?", store);
        assertThat(hierarchy.ancestorsOf(ScopeRef.location(store)))
                .containsExactly(ScopeRef.organization(organization));
    }
}
