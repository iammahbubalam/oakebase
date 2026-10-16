package com.oakebase.organization;

import com.oakebase.organization.api.query.LocationQuery;
import com.oakebase.organization.api.query.LocationReachQuery;
import com.oakebase.organization.api.query.OrgUnitQuery;
import com.oakebase.organization.api.type.LocationCapability;
import com.oakebase.organization.api.type.LocationUsage;
import com.oakebase.organization.api.view.LocationReach;
import com.oakebase.organization.api.view.LocationView;
import com.oakebase.organization.api.view.OrgUnitView;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.shared.LifecycleStatus;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.StatementCount;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every published read of locations and org units (core plan 25), seeded with raw SQL.
 *
 * <p>A fixture built through the service under test can agree with its bug and pass; rows inserted
 * directly cannot. This is the surface the other modules call, and the HTTP tests never touch it.
 *
 * <pre>
 *   Region NORTH (org unit) ── Area DHAKA (org unit)          Org unit SOUTH
 *   MALL  (location, operated by NORTH)                        KIOSK (location, operated by SOUTH, inside MALL)
 *     ├── FLOOR  (no org unit of its own: effectively NORTH)
 *     │     └── SHOP (effectively NORTH)
 *     └── KIOSK
 *   DHAKA-STORE (location, operated by DHAKA) ── BACK (no org unit: effectively DHAKA)
 *   LOOSE (location, no org unit anywhere)
 * </pre>
 */
@DisplayName("location published API")
class LocationPublishedApiIT extends AbstractIntegrationTest {

    @Autowired
    private LocationQuery locationQuery;

    @Autowired
    private OrgUnitQuery orgUnitQuery;

    @Autowired
    private LocationReachQuery reachQuery;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private jakarta.persistence.EntityManagerFactory entityManagerFactory;

    private UUID organization;
    private UUID otherOrganization;
    private UUID north;
    private UUID dhaka;
    private UUID south;
    private UUID mall;
    private UUID floor;
    private UUID shop;
    private UUID kiosk;
    private UUID dhakaStore;
    private UUID back;
    private UUID loose;

    @BeforeEach
    void seed() {
        organization = TestIdentities.organization(jdbc, "PA");
        otherOrganization = TestIdentities.organization(jdbc, "PB");
        north = TestIdentities.orgUnit(jdbc, organization, "NORTH", null);
        dhaka = TestIdentities.orgUnit(jdbc, organization, "DHAKA", north);
        south = TestIdentities.orgUnit(jdbc, organization, "SOUTH", null);
        mall = TestIdentities.location(jdbc, organization, "MALL", null, north, "OFFICE");
        floor = TestIdentities.location(jdbc, organization, "FLOOR", mall, null, "OFFICE");
        shop = TestIdentities.location(jdbc, organization, "SHOP", floor, null, "STORE", "HOLD_STOCK", "SELL");
        kiosk = TestIdentities.location(jdbc, organization, "KIOSK", mall, south, "STORE", "SELL");
        dhakaStore = TestIdentities.location(jdbc, organization, "DST", null, dhaka, "STORE", "HOLD_STOCK");
        back = TestIdentities.location(jdbc, organization, "BACK", dhakaStore, null, "STOCK_ROOM", "HOLD_STOCK");
        loose = TestIdentities.location(jdbc, organization, "LOOSE", null, null, "WAREHOUSE");
    }

    @Nested
    @DisplayName("LocationQuery")
    class Locations {

        @Test
        @DisplayName("findById returns the location with its type word, capabilities and own org unit")
        void findById() {
            LocationView view = locationQuery.findById(shop).orElseThrow();

            assertThat(view.id()).isEqualTo(shop);
            assertThat(view.organizationId()).isEqualTo(organization);
            assertThat(view.parentLocationId()).isEqualTo(floor);
            assertThat(view.usage()).isEqualTo(LocationUsage.INTERNAL);
            assertThat(view.typeCode()).isEqualTo("STORE");
            assertThat(view.operatedByOrgUnitId()).isNull();
            assertThat(view.capabilities()).containsExactlyInAnyOrder(
                    LocationCapability.HOLD_STOCK, LocationCapability.SELL);
            assertThat(view.can(LocationCapability.SELL)).isTrue();
            assertThat(view.can(LocationCapability.RECEIVE)).isFalse();
            assertThat(view.status()).isEqualTo(LifecycleStatus.ACTIVE);
            assertThat(view.isSystem()).isFalse();
        }

        @Test
        @DisplayName("the effective org unit is the location's own, else the nearest ancestor location's, else none")
        void effectiveOrgUnit() {
            assertThat(locationQuery.findById(mall).orElseThrow().effectiveOrgUnitId()).isEqualTo(north);
            assertThat(locationQuery.findById(floor).orElseThrow().effectiveOrgUnitId()).isEqualTo(north);
            assertThat(locationQuery.findById(shop).orElseThrow().effectiveOrgUnitId()).isEqualTo(north);
            assertThat(locationQuery.findById(kiosk).orElseThrow().effectiveOrgUnitId()).isEqualTo(south);
            assertThat(locationQuery.findById(back).orElseThrow().effectiveOrgUnitId()).isEqualTo(dhaka);
            assertThat(locationQuery.findById(loose).orElseThrow().effectiveOrgUnitId()).isNull();
        }

        @Test
        @DisplayName("findById of an unknown id is empty")
        void findByIdUnknown() {
            assertThat(locationQuery.findById(UUID.randomUUID())).isEmpty();
        }

        @Test
        @DisplayName("refsOf labels each existing id in one call and leaves unknown ids out")
        void refsOf() {
            var refs = locationQuery.refsOf(List.of(shop, kiosk, UUID.randomUUID()));

            assertThat(refs).containsOnlyKeys(shop, kiosk);
            assertThat(refs.get(shop).code().value()).startsWith("SHOP");
            assertThat(refs.get(shop).name()).isEqualTo("Location SHOP");
            assertThat(locationQuery.refsOf(List.of())).isEmpty();
        }

        @Test
        @DisplayName("findAllById returns each existing id with its capabilities and effective org unit, and leaves unknown ids out")
        void findAllById() {
            Map<UUID, LocationView> found = locationQuery.findAllById(List.of(shop, back, UUID.randomUUID()));

            assertThat(found).containsOnlyKeys(shop, back);
            assertThat(found.get(shop).capabilities()).containsExactlyInAnyOrder(
                    LocationCapability.HOLD_STOCK, LocationCapability.SELL);
            assertThat(found.get(shop).effectiveOrgUnitId()).isEqualTo(north);
            assertThat(found.get(back).effectiveOrgUnitId()).isEqualTo(dhaka);
            assertThat(locationQuery.findAllById(List.of())).isEmpty();
        }

        @Test
        @DisplayName("findAllById costs the same number of statements for 2 ids as for 10")
        void findAllByIdIsFlat() {
            var few = StatementCount.of(entityManagerFactory, () -> locationQuery.findAllById(List.of(shop, back)));
            var many = StatementCount.of(entityManagerFactory, () -> locationQuery.findAllById(
                    List.of(mall, floor, shop, kiosk, dhakaStore, back, loose, shop, back, mall)));

            assertThat(many.statements()).isEqualTo(few.statements());
        }

        @Test
        @DisplayName("findByOrganization lists the ordinary locations by code, archived included, never the system one")
        void findByOrganization() {
            TestIdentities.transitLocation(jdbc, organization);
            jdbc.update("UPDATE organization.location SET status = 'ARCHIVED' WHERE id = ?", loose);

            List<LocationView> found = locationQuery.findByOrganization(organization);

            assertThat(found).extracting(LocationView::id)
                    .containsExactlyInAnyOrder(mall, floor, shop, kiosk, dhakaStore, back, loose);
            assertThat(found).extracting(view -> view.code().value()).isSorted();
            assertThat(found).noneMatch(LocationView::isSystem);
            assertThat(found).filteredOn(view -> view.id().equals(loose))
                    .singleElement().extracting(LocationView::status).isEqualTo(LifecycleStatus.ARCHIVED);
            assertThat(locationQuery.findByOrganization(otherOrganization)).isEmpty();
        }

        @Test
        @DisplayName("transitOf is the organization's system location, or empty when it has none")
        void transitOf() {
            assertThat(locationQuery.transitOf(organization)).isEmpty();

            UUID transit = TestIdentities.transitLocation(jdbc, organization);
            LocationView view = locationQuery.transitOf(organization).orElseThrow();

            assertThat(view.id()).isEqualTo(transit);
            assertThat(view.usage()).isEqualTo(LocationUsage.TRANSIT);
            assertThat(view.isSystem()).isTrue();
            assertThat(view.typeCode()).isNull();
            assertThat(view.capabilities()).containsExactly(LocationCapability.HOLD_STOCK);
            assertThat(locationQuery.transitOf(otherOrganization)).isEmpty();
        }
    }

    @Nested
    @DisplayName("OrgUnitQuery")
    class OrgUnits {

        @Test
        @DisplayName("findById returns the org unit with its parent and kind")
        void findById() {
            OrgUnitView view = orgUnitQuery.findById(dhaka).orElseThrow();

            assertThat(view.organizationId()).isEqualTo(organization);
            assertThat(view.parentOrgUnitId()).isEqualTo(north);
            assertThat(view.kind()).isEqualTo("UNIT");
            assertThat(view.status()).isEqualTo(LifecycleStatus.ACTIVE);
            assertThat(orgUnitQuery.findById(UUID.randomUUID())).isEmpty();
        }

        @Test
        @DisplayName("subtreeIds is the unit and everything beneath it, and nothing for an unknown id")
        void subtreeIds() {
            UUID branch = TestIdentities.orgUnit(jdbc, organization, "BRANCH", dhaka);
            assertThat(orgUnitQuery.subtreeIds(north)).containsExactlyInAnyOrder(north, dhaka, branch);
            assertThat(orgUnitQuery.subtreeIds(dhaka)).containsExactlyInAnyOrder(dhaka, branch);
            assertThat(orgUnitQuery.subtreeIds(branch)).containsExactly(branch);
            assertThat(orgUnitQuery.subtreeIds(south)).containsExactly(south);
            assertThat(orgUnitQuery.subtreeIds(UUID.randomUUID())).isEmpty();
        }

        @Test
        @DisplayName("refsOf labels each existing id in one call")
        void refsOf() {
            Map<UUID, ?> refs = orgUnitQuery.refsOf(Set.of(north, south, UUID.randomUUID()));

            assertThat(refs).containsOnlyKeys(north, south);
            assertThat(orgUnitQuery.refsOf(List.of())).isEmpty();
        }
    }

    @Nested
    @DisplayName("LocationReachQuery.within")
    class Reach {

        private Set<UUID> reachedBy(ScopeRef... scopes) {
            LocationReach reach = reachQuery.within(organization, List.of(scopes));
            assertThat(reach.all()).isFalse();
            return reach.ids();
        }

        @Test
        @DisplayName("an organization scope reaches every location")
        void organizationScope() {
            LocationReach reach = reachQuery.within(organization, List.of(ScopeRef.organization(organization)));

            assertThat(reach.all()).isTrue();
            assertThat(reach.contains(UUID.randomUUID())).isTrue();
        }

        @Test
        @DisplayName("another organization's scope reaches nothing here")
        void foreignOrganizationScope() {
            LocationReach reach = reachQuery.within(organization, List.of(ScopeRef.organization(otherOrganization)));

            assertThat(reach.isEmpty()).isTrue();
        }

        @Test
        @DisplayName("no scopes reach nothing")
        void nothing() {
            assertThat(reachQuery.within(organization, List.of()).isEmpty()).isTrue();
        }

        @Test
        @DisplayName("an org unit reaches the locations it effectively operates - its own, and the sub-locations that name no unit")
        void orgUnitScope() {
            assertThat(reachedBy(ScopeRef.orgUnit(north)))
                    .containsExactlyInAnyOrder(mall, floor, shop, dhakaStore, back);
        }

        @Test
        @DisplayName("...but not a sub-location that names a different org unit of its own")
        void orgUnitDoesNotEnterAnotherUnitsSubLocation() {
            assertThat(reachedBy(ScopeRef.orgUnit(north))).doesNotContain(kiosk);
            assertThat(reachedBy(ScopeRef.orgUnit(south))).containsExactly(kiosk);
        }

        @Test
        @DisplayName("a child org unit reaches only its own locations")
        void childOrgUnit() {
            assertThat(reachedBy(ScopeRef.orgUnit(dhaka))).containsExactlyInAnyOrder(dhakaStore, back);
        }

        @Test
        @DisplayName("a location scope reaches the location and everything beneath it, whatever org unit they name")
        void locationScope() {
            assertThat(reachedBy(ScopeRef.location(mall))).containsExactlyInAnyOrder(mall, floor, shop, kiosk);
            assertThat(reachedBy(ScopeRef.location(floor))).containsExactlyInAnyOrder(floor, shop);
            assertThat(reachedBy(ScopeRef.location(shop))).containsExactly(shop);
        }

        @Test
        @DisplayName("several scopes reach the union; an unknown id adds nothing")
        void union() {
            assertThat(reachedBy(ScopeRef.orgUnit(south), ScopeRef.location(loose),
                    ScopeRef.location(UUID.randomUUID())))
                    .containsExactlyInAnyOrder(kiosk, loose);
        }

        @Test
        @DisplayName("a scope of another organization's location reaches nothing here")
        void foreignLocation() {
            UUID foreign = TestIdentities.location(jdbc, otherOrganization, "F", null, null, "STORE");

            assertThat(reachQuery.within(organization, List.of(ScopeRef.location(foreign))).isEmpty()).isTrue();
        }

        @Test
        @DisplayName("the result of an empty-handed caller can be told apart from everything")
        void emptyIsNotAll() {
            LocationReach nothing = reachQuery.within(organization, List.of());

            assertThat(nothing.all()).isFalse();
            assertThat(nothing.contains(shop)).isFalse();
            assertThat(Optional.of(nothing).filter(LocationReach::isEmpty)).isPresent();
        }
    }
}
