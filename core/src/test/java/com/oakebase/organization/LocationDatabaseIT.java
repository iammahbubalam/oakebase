package com.oakebase.organization;

import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * What the database itself refuses for locations and org units (core plan 25) - raw SQL only, no service in
 * the way, so a repair script or a future importer meets the same walls the application does.
 *
 * <p>The tree guards matter most: the authorization path walks these trees on every request, so a loop
 * would be an outage. Each test here fails if the matching constraint or trigger is deleted.
 */
@DisplayName("location and org unit schema")
class LocationDatabaseIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    private UUID organization;
    private UUID otherOrganization;

    @BeforeEach
    void seed() {
        organization = TestIdentities.organization(jdbc, "LD");
        otherOrganization = TestIdentities.organization(jdbc, "LX");
    }

    private UUID store(UUID organizationId, UUID parent) {
        return TestIdentities.location(jdbc, organizationId, "S", parent, null, "STORE", "HOLD_STOCK");
    }

    private void rejects(String sql, Object... args) {
        assertThatThrownBy(() -> jdbc.update(sql, args)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Nested
    @DisplayName("the location tree")
    class LocationTree {

        @Test
        @DisplayName("a location cannot be its own parent")
        void notItsOwnParent() {
            UUID a = store(organization, null);

            rejects("UPDATE organization.location SET parent_location_id = id WHERE id = ?", a);
        }

        @Test
        @DisplayName("a loop through two locations is refused by the trigger")
        void noTwoLoop() {
            UUID a = store(organization, null);
            UUID b = store(organization, a);

            assertThatThrownBy(() -> jdbc.update(
                    "UPDATE organization.location SET parent_location_id = ? WHERE id = ?", b, a))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("its own ancestor");
        }

        @Test
        @DisplayName("a loop through a long chain is refused too")
        void noLongLoop() {
            UUID a = store(organization, null);
            UUID b = store(organization, a);
            UUID c = store(organization, b);
            UUID d = store(organization, c);

            assertThatThrownBy(() -> jdbc.update(
                    "UPDATE organization.location SET parent_location_id = ? WHERE id = ?", d, a))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("its own ancestor");
        }

        @Test
        @DisplayName("moving a subtree under a deep node is refused when its deepest node would pass 32 - the depth guard looks down as well as up")
        void subtreeMoveBackstop() {
            // Found by the plan-25 migration audit: the trigger only counted the moved row's ancestors.
            UUID tail = store(organization, null);
            for (int level = 2; level <= 20; level++) {
                tail = store(organization, tail);
            }
            UUID head = store(organization, null);
            UUID walk = head;
            for (int level = 2; level <= 20; level++) {
                walk = store(organization, walk);
            }
            UUID newParent = tail;
            UUID movedHead = head;

            assertThatThrownBy(() -> jdbc.update(
                    "UPDATE organization.location SET parent_location_id = ? WHERE id = ?", newParent, movedHead))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("subtree");
        }

        @Test
        @DisplayName("the same guard holds for org units: a loop and a subtree pushed past 32 are refused")
        void orgUnitTreeBackstop() {
            UUID a = TestIdentities.orgUnit(jdbc, organization, "DA", null);
            UUID b = TestIdentities.orgUnit(jdbc, organization, "DB", a);
            assertThatThrownBy(() -> jdbc.update(
                    "UPDATE organization.org_unit SET parent_org_unit_id = ? WHERE id = ?", b, a))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("its own ancestor");

            UUID tail = TestIdentities.orgUnit(jdbc, organization, "DT", null);
            for (int level = 2; level <= 20; level++) {
                tail = TestIdentities.orgUnit(jdbc, organization, "DT", tail);
            }
            UUID head = TestIdentities.orgUnit(jdbc, organization, "DH", null);
            UUID walk = head;
            for (int level = 2; level <= 20; level++) {
                walk = TestIdentities.orgUnit(jdbc, organization, "DH", walk);
            }
            UUID newParent = tail;
            UUID movedHead = head;
            assertThatThrownBy(() -> jdbc.update(
                    "UPDATE organization.org_unit SET parent_org_unit_id = ? WHERE id = ?", newParent, movedHead))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("subtree");
        }

        @Test
        @DisplayName("a chain 32 deep is accepted and a chain 33 deep is refused")
        void depthBackstop() {
            UUID parent = store(organization, null);
            for (int level = 2; level <= 32; level++) {
                parent = store(organization, parent);
            }
            UUID deepest = parent;

            assertThatThrownBy(() -> store(organization, deepest))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("32 levels");
        }

        @Test
        @DisplayName("a parent in another organization is refused - a tree never crosses two companies")
        void parentMustBeSameOrganization() {
            UUID foreign = store(otherOrganization, null);

            assertThatThrownBy(() -> store(organization, foreign))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        @DisplayName("an org unit in another organization is refused")
        void orgUnitMustBeSameOrganization() {
            UUID foreignUnit = TestIdentities.orgUnit(jdbc, otherOrganization, "FU", null);

            assertThatThrownBy(() -> TestIdentities.location(jdbc, organization, "S", null, foreignUnit,
                    "STORE"))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        @DisplayName("the same code twice in one organization is refused; in two organizations it is allowed")
        void codeUniquePerOrganization() {
            jdbc.update("""
                    INSERT INTO organization.location (organization_id, location_type_id, code, name)
                    VALUES (?, (SELECT id FROM organization.location_type WHERE code = 'STORE' AND organization_id IS NULL),
                            'DUP', 'First')
                    """, organization);

            rejects("""
                    INSERT INTO organization.location (organization_id, location_type_id, code, name)
                    VALUES (?, (SELECT id FROM organization.location_type WHERE code = 'STORE' AND organization_id IS NULL),
                            'DUP', 'Second')
                    """, organization);
            jdbc.update("""
                    INSERT INTO organization.location (organization_id, location_type_id, code, name)
                    VALUES (?, (SELECT id FROM organization.location_type WHERE code = 'STORE' AND organization_id IS NULL),
                            'DUP', 'Other company')
                    """, otherOrganization);
        }

        @Test
        @DisplayName("an ordinary location needs a type; the system location must not have one")
        void typeIffInternal() {
            rejects("INSERT INTO organization.location (organization_id, code, name) VALUES (?, 'NOTYPE', 'x')",
                    organization);
            UUID storeType = jdbc.queryForObject(
                    "SELECT id FROM organization.location_type WHERE code = 'STORE' AND organization_id IS NULL",
                    UUID.class);
            rejects("""
                    INSERT INTO organization.location (organization_id, usage, location_type_id, code, name)
                    VALUES (?, 'TRANSIT', ?, 'SYS-TRANSIT', 'x')
                    """, organization, storeType);
        }

        @Test
        @DisplayName("the system location stands alone: no parent, no org unit")
        void systemStandsAlone() {
            UUID parent = store(organization, null);
            UUID unit = TestIdentities.orgUnit(jdbc, organization, "U", null);

            rejects("""
                    INSERT INTO organization.location (organization_id, usage, parent_location_id, code, name)
                    VALUES (?, 'TRANSIT', ?, 'SYS-TRANSIT', 'x')
                    """, organization, parent);
            rejects("""
                    INSERT INTO organization.location (organization_id, usage, operated_by_org_unit_id, code, name)
                    VALUES (?, 'TRANSIT', ?, 'SYS-TRANSIT', 'x')
                    """, organization, unit);
        }

        @Test
        @DisplayName("an organization has at most one system location")
        void oneSystemLocation() {
            TestIdentities.transitLocation(jdbc, organization);

            assertThatThrownBy(() -> TestIdentities.transitLocation(jdbc, organization))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        @DisplayName("usage, status, country and capability values are restricted")
        void restrictedValues() {
            UUID a = store(organization, null);

            rejects("UPDATE organization.location SET status = 'GONE' WHERE id = ?", a);
            rejects("UPDATE organization.location SET address_country = 'bd' WHERE id = ?", a);
            rejects("UPDATE organization.location SET usage = 'VIEW' WHERE id = ?", a);
            rejects("INSERT INTO organization.location_capability (location_id, capability) VALUES (?, 'FLY')", a);
        }
    }

    @Nested
    @DisplayName("the org unit tree")
    class OrgUnitTree {

        @Test
        @DisplayName("an org unit cannot be its own parent, and a loop is refused by the trigger")
        void noLoops() {
            UUID a = TestIdentities.orgUnit(jdbc, organization, "A", null);
            UUID b = TestIdentities.orgUnit(jdbc, organization, "B", a);

            rejects("UPDATE organization.org_unit SET parent_org_unit_id = id WHERE id = ?", a);
            assertThatThrownBy(() -> jdbc.update(
                    "UPDATE organization.org_unit SET parent_org_unit_id = ? WHERE id = ?", b, a))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("its own ancestor");
        }

        @Test
        @DisplayName("a parent in another organization is refused")
        void parentMustBeSameOrganization() {
            UUID foreign = TestIdentities.orgUnit(jdbc, otherOrganization, "F", null);

            assertThatThrownBy(() -> TestIdentities.orgUnit(jdbc, organization, "C", foreign))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        @DisplayName("a blank kind is refused")
        void kindRequired() {
            rejects("""
                    INSERT INTO organization.org_unit (organization_id, kind, code, name)
                    VALUES (?, '  ', 'K', 'x')
                    """, organization);
        }
    }

    @Nested
    @DisplayName("the seeded data")
    class Seeds {

        @Test
        @DisplayName("every system location type is present with its default capabilities")
        void systemTypes() {
            List<String> store = jdbc.queryForList("""
                    SELECT c.capability FROM organization.location_type_capability c
                    JOIN organization.location_type t ON t.id = c.location_type_id
                    WHERE t.code = 'STORE' AND t.organization_id IS NULL ORDER BY 1
                    """, String.class);
            List<String> stockLocation = jdbc.queryForList("""
                    SELECT c.capability FROM organization.location_type_capability c
                    JOIN organization.location_type t ON t.id = c.location_type_id
                    WHERE t.code = 'WAREHOUSE' AND t.organization_id IS NULL ORDER BY 1
                    """, String.class);
            Integer office = jdbc.queryForObject("""
                    SELECT count(*) FROM organization.location_type_capability c
                    JOIN organization.location_type t ON t.id = c.location_type_id
                    WHERE t.code = 'OFFICE'
                    """, Integer.class);

            assertThat(store).containsExactly("HOLD_STOCK", "RECEIVE", "SELL");
            assertThat(stockLocation).containsExactly("HOLD_STOCK", "RECEIVE");
            assertThat(office).isZero();
        }

        @Test
        @DisplayName("the seeded organization has its system In transit location, able to hold stock")
        void seededTransit() {
            List<String> capabilities = jdbc.queryForList("""
                    SELECT c.capability FROM organization.location l
                    JOIN organization.location_capability c ON c.location_id = l.id
                    WHERE l.organization_id = ? AND l.usage = 'TRANSIT'
                    """, String.class, TestIdentities.MAIN_ORGANIZATION);

            assertThat(capabilities).containsExactly("HOLD_STOCK");
        }

        @Test
        @DisplayName("type codes are unique among system types and within one company; another company may reuse a company code")
        void typeCodesUnique() {
            rejects("INSERT INTO organization.location_type (code, name) VALUES ('STORE', 'Another store')");
            UUID id = jdbc.queryForObject("""
                    INSERT INTO organization.location_type (organization_id, code, name)
                    VALUES (?, 'SHOWROOM', 'Showroom') RETURNING id
                    """, UUID.class, organization);
            assertThat(id).isNotNull();
            rejects("INSERT INTO organization.location_type (organization_id, code, name) VALUES (?, 'SHOWROOM', 'Again')",
                    organization);
            // The same code in another company is a different type.
            jdbc.update("INSERT INTO organization.location_type (organization_id, code, name) VALUES (?, 'SHOWROOM', 'Showroom')",
                    otherOrganization);
        }
    }
}
