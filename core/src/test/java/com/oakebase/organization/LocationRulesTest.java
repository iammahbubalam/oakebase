package com.oakebase.organization;

import com.oakebase.organization.api.type.LocationCapability;
import com.oakebase.organization.api.type.LocationUsage;
import com.oakebase.organization.internal.domain.ContainerPolicy;
import com.oakebase.organization.internal.domain.Location;
import com.oakebase.organization.internal.domain.LocationType;
import com.oakebase.organization.internal.domain.OrgUnit;
import com.oakebase.organization.internal.error.OrganizationError;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.shared.Address;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The rules of locations, org units and location types (core plan 25) with no database and no Spring.
 *
 * <p>What needs another row - same organization, no loop through descendants, depth, a free code - is the
 * service's and is proven in {@code LocationApiIT}; what the aggregate can decide alone is proven here, and
 * each test fails if its rule is deleted.
 */
@DisplayName("location aggregates")
class LocationRulesTest {

    private static final UUID ORG = UUID.randomUUID();
    private static final UUID TYPE = UUID.randomUUID();

    private static Location aStore() {
        Location location = Location.create(ORG, Code.of("GUL"), "Gulshan Store", null, TYPE, null,
                Set.of(LocationCapability.HOLD_STOCK, LocationCapability.SELL), null, null, null);
        ReflectionTestUtils.setField(location, "id", UUID.randomUUID());
        return location;
    }

    private static DomainException refusal(Runnable action) {
        try {
            action.run();
        } catch (DomainException e) {
            return e;
        }
        throw new AssertionError("expected a DomainException");
    }

    @Nested
    @DisplayName("Location")
    class LocationRules {

        @Test
        @DisplayName("starts active, internal, with the capabilities it was given")
        void defaults() {
            Location store = aStore();

            assertThat(store.getStatus()).isEqualTo(LifecycleStatus.ACTIVE);
            assertThat(store.getUsage()).isEqualTo(LocationUsage.INTERNAL);
            assertThat(store.isSystem()).isFalse();
            assertThat(store.getCapabilities()).containsExactlyInAnyOrder(
                    LocationCapability.HOLD_STOCK, LocationCapability.SELL);
            assertThat(store.can(LocationCapability.SELL)).isTrue();
            assertThat(store.can(LocationCapability.RECEIVE)).isFalse();
        }

        @Test
        @DisplayName("an office may have no capabilities at all")
        void noCapabilities() {
            Location office = Location.create(ORG, Code.of("HQ"), "Head office", null, TYPE, null,
                    Set.of(), null, null, null);

            assertThat(office.getCapabilities()).isEmpty();
        }

        @Test
        @DisplayName("capabilities can be switched on and off, and the change replaces the set")
        void switchCapabilities() {
            Location store = aStore();

            store.switchCapabilities(Set.of(LocationCapability.RECEIVE));

            assertThat(store.getCapabilities()).containsExactly(LocationCapability.RECEIVE);
            assertThat(store.can(LocationCapability.SELL)).isFalse();
        }

        @Test
        @DisplayName("cannot be placed inside itself")
        void notItsOwnParent() {
            Location store = aStore();

            assertThat(refusal(() -> store.moveTo(store.getId(), null)).errorCode())
                    .isEqualTo(OrganizationError.LOCATION_PARENT_LOOP);
        }

        @Test
        @DisplayName("moves under another location and another org unit, or back to the top")
        void moves() {
            Location store = aStore();
            UUID parent = UUID.randomUUID();
            UUID unit = UUID.randomUUID();

            store.moveTo(parent, unit);
            assertThat(store.getParentLocationId()).isEqualTo(parent);
            assertThat(store.getOperatedByOrgUnitId()).isEqualTo(unit);

            store.moveTo(null, null);
            assertThat(store.getParentLocationId()).isNull();
            assertThat(store.getOperatedByOrgUnitId()).isNull();
        }

        @Test
        @DisplayName("a retype keeps the capabilities - a type's defaults are copied once, at creation")
        void retypeKeepsCapabilities() {
            Location store = aStore();

            store.retype(UUID.randomUUID());

            assertThat(store.getCapabilities()).containsExactlyInAnyOrder(
                    LocationCapability.HOLD_STOCK, LocationCapability.SELL);
        }

        @Test
        @DisplayName("an archived location is read-only until activated")
        void archivedIsReadOnly() {
            Location store = aStore();
            store.archive();

            assertThat(refusal(() -> store.updateDetails("New", null, null, null)).errorCode())
                    .isEqualTo(CommonError.ARCHIVED);
            assertThat(refusal(() -> store.moveTo(null, null)).errorCode()).isEqualTo(CommonError.ARCHIVED);
            assertThat(refusal(() -> store.switchCapabilities(Set.of())).errorCode()).isEqualTo(CommonError.ARCHIVED);
            assertThat(refusal(() -> store.retype(UUID.randomUUID())).errorCode()).isEqualTo(CommonError.ARCHIVED);

            store.activate();
            store.updateDetails("New", Address.empty(), null, null);
            assertThat(store.getName()).isEqualTo("New");
        }

        @Test
        @DisplayName("blank names are refused")
        void nameRequired() {
            assertThatThrownBy(() -> Location.create(ORG, Code.of("X"), " ", null, TYPE, null,
                    Set.of(), null, null, null)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("the system transit location")
    class TransitRules {

        @Test
        @DisplayName("stands alone, holds stock, and has no type")
        void shape() {
            Location transit = Location.transitFor(ORG);

            assertThat(transit.getUsage()).isEqualTo(LocationUsage.TRANSIT);
            assertThat(transit.isSystem()).isTrue();
            assertThat(transit.getCode()).isEqualTo(Location.TRANSIT_CODE);
            assertThat(transit.getParentLocationId()).isNull();
            assertThat(transit.getOperatedByOrgUnitId()).isNull();
            assertThat(transit.getLocationTypeId()).isNull();
            assertThat(transit.getCapabilities()).containsExactly(LocationCapability.HOLD_STOCK);
        }

        @Test
        @DisplayName("cannot be edited, moved, retyped, re-capabilitied, archived or activated")
        void immutable() {
            Location transit = Location.transitFor(ORG);

            Runnable[] changes = {
                    () -> transit.updateDetails("Other", null, null, null),
                    () -> transit.moveTo(UUID.randomUUID(), null),
                    () -> transit.retype(UUID.randomUUID()),
                    () -> transit.switchCapabilities(Set.of(LocationCapability.SELL)),
                    transit::archive,
                    transit::activate};

            for (Runnable change : changes) {
                assertThat(refusal(change).errorCode()).isEqualTo(OrganizationError.LOCATION_IS_SYSTEM);
            }
        }
    }

    @Nested
    @DisplayName("OrgUnit")
    class OrgUnitRules {

        private OrgUnit aRegion() {
            OrgUnit unit = OrgUnit.create(ORG, Code.of("DHK"), "Region", "Region Dhaka", null);
            ReflectionTestUtils.setField(unit, "id", UUID.randomUUID());
            return unit;
        }

        @Test
        @DisplayName("starts active at the top with its kind and name")
        void defaults() {
            OrgUnit region = aRegion();

            assertThat(region.getStatus()).isEqualTo(LifecycleStatus.ACTIVE);
            assertThat(region.getParentOrgUnitId()).isNull();
            assertThat(region.getKind()).isEqualTo("Region");
            assertThat(region.getName()).isEqualTo("Region Dhaka");
        }

        @Test
        @DisplayName("cannot be placed inside itself")
        void notItsOwnParent() {
            OrgUnit region = aRegion();

            assertThat(refusal(() -> region.moveTo(region.getId())).errorCode())
                    .isEqualTo(OrganizationError.ORG_UNIT_PARENT_LOOP);
        }

        @Test
        @DisplayName("kind and name are required, and kind is bounded")
        void validation() {
            assertThatThrownBy(() -> OrgUnit.create(ORG, Code.of("X"), " ", "Name", null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> OrgUnit.create(ORG, Code.of("X"), "K".repeat(31), "Name", null))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("an archived org unit is read-only")
        void archivedIsReadOnly() {
            OrgUnit region = aRegion();
            region.archive();

            assertThat(refusal(() -> region.update("Area", "Gulshan")).errorCode()).isEqualTo(CommonError.ARCHIVED);
            assertThat(refusal(() -> region.moveTo(null)).errorCode()).isEqualTo(CommonError.ARCHIVED);
        }
    }

    @Nested
    @DisplayName("LocationType")
    class LocationTypeRules {

        @Test
        @DisplayName("a company's own type carries its default capabilities and can change them")
        void companyType() {
            LocationType showroom = LocationType.forCompany(ORG, Code.of("SHOWROOM"), "Showroom",
                    Set.of(LocationCapability.SELL, LocationCapability.HOLD_STOCK));

            assertThat(showroom.isSystem()).isFalse();
            assertThat(showroom.getCapabilities()).containsExactlyInAnyOrder(
                    LocationCapability.SELL, LocationCapability.HOLD_STOCK);

            showroom.update("Show room", Set.of(LocationCapability.SELL));
            assertThat(showroom.getName()).isEqualTo("Show room");
            assertThat(showroom.getCapabilities()).containsExactly(LocationCapability.SELL);
        }

        @Test
        @DisplayName("a system type (no organization) is read-only")
        void systemTypeIsReadOnly() {
            LocationType system = LocationType.forCompany(ORG, Code.of("STORE"), "Store", Set.of());
            ReflectionTestUtils.setField(system, "organizationId", null);

            assertThat(system.isSystem()).isTrue();
            assertThat(refusal(() -> system.update("Shop", Set.of())).errorCode())
                    .isEqualTo(OrganizationError.LOCATION_TYPE_IS_SYSTEM);
            assertThat(refusal(system::archive).errorCode()).isEqualTo(OrganizationError.LOCATION_TYPE_IS_SYSTEM);
            assertThat(refusal(system::activate).errorCode()).isEqualTo(OrganizationError.LOCATION_TYPE_IS_SYSTEM);
        }
    }

    @Nested
    @DisplayName("ContainerPolicy - who has authority over a restructure (rule 21)")
    class ContainerRules {

        private final UUID parent = UUID.randomUUID();
        private final UUID unit = UUID.randomUUID();

        @Test
        @DisplayName("a location's container is its parent location first")
        void parentLocationWins() {
            assertThat(ContainerPolicy.containerOfLocation(ORG, parent, unit)).isEqualTo(ScopeRef.location(parent));
        }

        @Test
        @DisplayName("without a parent it is the org unit that operates it")
        void thenTheOrgUnit() {
            assertThat(ContainerPolicy.containerOfLocation(ORG, null, unit)).isEqualTo(ScopeRef.orgUnit(unit));
        }

        @Test
        @DisplayName("with neither it is the organization")
        void thenTheOrganization() {
            assertThat(ContainerPolicy.containerOfLocation(ORG, null, null)).isEqualTo(ScopeRef.organization(ORG));
        }

        @Test
        @DisplayName("an org unit's container is its parent org unit, else the organization")
        void orgUnitContainer() {
            assertThat(ContainerPolicy.containerOfOrgUnit(ORG, unit)).isEqualTo(ScopeRef.orgUnit(unit));
            assertThat(ContainerPolicy.containerOfOrgUnit(ORG, null)).isEqualTo(ScopeRef.organization(ORG));
        }
    }
}
