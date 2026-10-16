package com.oakebase.organization;

import com.oakebase.organization.internal.permission.OrganizationPermission;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import org.springframework.http.HttpHeaders;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * <strong>Test 6 of the nine, and rule 21.</strong> Restructuring needs authority over the <em>container</em>,
 * not the thing itself - otherwise a manager granted at one store could move that store out from under
 * its regional manager (hiding it from them), or switch on {@code SELL} or {@code RECEIVE} for itself.
 *
 * <pre>
 *   org unit NORTH            org unit SOUTH
 *     STORE   (operated by NORTH)        FAR (operated by SOUTH)
 *       └ BACK (sub-location)
 *     SIBLING (operated by NORTH)
 * </pre>
 *
 * <p>Callers hold exactly one grant each: an organization admin, a regional manager at NORTH, a store
 * manager at STORE, and a manager of the far store. Every refusal also proves nothing was written.
 */
@DisplayName("container authority (rule 21)")
class ContainerAuthorityIT extends AbstractLocationHttpIT {

    private UUID organization;
    private UUID north;
    private UUID south;
    private UUID store;
    private UUID back;
    private UUID sibling;
    private UUID far;

    private String admin;
    private String regional;
    private String storeManager;
    private String farManager;

    @BeforeEach
    void setUp() {
        organization = TestIdentities.organization(jdbc, "CA");
        north = TestIdentities.orgUnit(jdbc, organization, "NORTH", null);
        south = TestIdentities.orgUnit(jdbc, organization, "SOUTH", null);
        store = TestIdentities.location(jdbc, organization, "STORE", null, north, "STORE", "HOLD_STOCK", "SELL");
        back = TestIdentities.location(jdbc, organization, "BACK", store, null, "STOCK_ROOM", "HOLD_STOCK");
        sibling = TestIdentities.location(jdbc, organization, "SIB", null, north, "STORE", "HOLD_STOCK");
        far = TestIdentities.location(jdbc, organization, "FAR", null, south, "STORE", "HOLD_STOCK");

        admin = admin(organization);
        regional = staff(organization, "ORG_UNIT", north, EVERYTHING);
        storeManager = staff(organization, "LOCATION", store,
                OrganizationPermission.LOCATION_READ, OrganizationPermission.LOCATION_MANAGE);
        farManager = staff(organization, "LOCATION", far,
                OrganizationPermission.LOCATION_READ, OrganizationPermission.LOCATION_MANAGE);
    }

    private ResultActions updateAs(String caller, UUID location, Object... overrides) throws Exception {
        return sendJson(caller, put("/api/v1/locations/" + location), etag("location", location),
                updateBody(location, overrides));
    }

    private String row(UUID location) {
        return jdbc.queryForObject("""
                SELECT concat_ws('|', name, parent_location_id, operated_by_org_unit_id, location_type_id, status,
                    (SELECT string_agg(capability, ',' ORDER BY capability) FROM organization.location_capability
                     WHERE location_id = l.id))
                FROM organization.location l WHERE id = ?
                """, String.class, location);
    }

    @Nested
    @DisplayName("a store manager (a grant at the store alone)")
    class StoreManager {

        @Test
        @DisplayName("may edit the store's own name and contact details")
        void editsOwnDetails() throws Exception {
            updateAs(storeManager, store, "name", "Gulshan Store (renovated)").andExpect(status().isOk());
        }

        @Test
        @DisplayName("may NOT move the store under another location, another org unit, or to the top")
        void cannotMove() throws Exception {
            String before = row(store);

            updateAs(storeManager, store, "parentLocationId", sibling.toString()).andExpect(status().isForbidden());
            updateAs(storeManager, store, "operatedByOrgUnitId", south.toString()).andExpect(status().isForbidden());
            updateAs(storeManager, store, "operatedByOrgUnitId", null).andExpect(status().isForbidden());

            assertThat(row(store)).as("nothing was written").isEqualTo(before);
        }

        @Test
        @DisplayName("may NOT move the store into a location they also manage - leaving its current container takes authority there too")
        void cannotLeaveItsContainer() throws Exception {
            // Manages the store AND the sibling: the destination is theirs, the source (NORTH) is not.
            UUID account = TestIdentities.account(jdbc, "two", organization);
            UUID role = TestIdentities.role(jdbc, "TW", "Two stores", organization,
                    OrganizationPermission.LOCATION_READ.code(), OrganizationPermission.LOCATION_MANAGE.code());
            TestIdentities.assign(jdbc, account, role, "LOCATION", store);
            TestIdentities.assign(jdbc, account, role, "LOCATION", sibling);
            String twoStores = "Bearer " + tokens.issue(com.oakebase.platform.api.security.PrincipalType.STAFF, account);
            String before = row(store);

            updateAs(twoStores, store, "parentLocationId", sibling.toString()).andExpect(status().isForbidden());

            assertThat(row(store)).isEqualTo(before);
        }

        @Test
        @DisplayName("may NOT switch capabilities on or off for the store, nor retype it")
        void cannotGrantItselfCapabilities() throws Exception {
            String before = row(store);

            updateAs(storeManager, store, "capabilities", List.of("HOLD_STOCK", "SELL", "RECEIVE"))
                    .andExpect(status().isForbidden());
            updateAs(storeManager, store, "capabilities", List.of()).andExpect(status().isForbidden());
            updateAs(storeManager, store, "locationTypeId", systemType("WAREHOUSE").toString())
                    .andExpect(status().isForbidden());

            assertThat(row(store)).isEqualTo(before);
        }

        @Test
        @DisplayName("may NOT archive the store")
        void cannotArchive() throws Exception {
            send(storeManager, post("/api/v1/locations/" + back + "/archive")).andExpect(status().isOk());
            send(storeManager, post("/api/v1/locations/" + store + "/archive")).andExpect(status().isForbidden());

            assertThat(jdbc.queryForObject("SELECT status FROM organization.location WHERE id = ?",
                    String.class, store)).isEqualTo("ACTIVE");
        }

        @Test
        @DisplayName("may create a sub-location inside its own store - the store is the container - but not a top-level location or one inside a sibling")
        void createsOnlyInsideItsOwnStore() throws Exception {
            var inside = body("organizationId", organization.toString(), "code", UniqueCode.of("RM"), "name", "Cold room",
                    "parentLocationId", store.toString(), "locationTypeId", systemType("STOCK_ROOM").toString());
            sendJson(storeManager, post("/api/v1/locations"), inside).andExpect(status().isCreated());

            sendJson(storeManager, post("/api/v1/locations"), body("organizationId", organization.toString(),
                    "code", UniqueCode.of("TOP"), "name", "Top", "locationTypeId", systemType("STORE").toString()))
                    .andExpect(status().isForbidden());
            sendJson(storeManager, post("/api/v1/locations"), body("organizationId", organization.toString(),
                    "code", UniqueCode.of("SB"), "name", "In a sibling", "parentLocationId", sibling.toString(),
                    "locationTypeId", systemType("STORE").toString())).andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("may NOT hand a sub-location to an org unit - the unit is a dimension of authority of its own, so the parent being his is not enough")
        void cannotReassignASubLocationsOrgUnit() throws Exception {
            // Found by the plan-25 module audit: with a parent location the container is the parent whatever the
            // unit says, so changing only operatedByOrgUnitId passed both container checks. The attack: hide the
            // back room from NORTH's regional manager (and stamp everything there SOUTH) from inside the store.
            UUID back = TestIdentities.location(jdbc, organization, "BK", store, null, "STOCK_ROOM", "HOLD_STOCK");
            String before = row(back);

            updateAs(storeManager, back, "operatedByOrgUnitId", south.toString()).andExpect(status().isForbidden());
            sendJson(storeManager, post("/api/v1/locations"), body("organizationId", organization.toString(),
                    "code", UniqueCode.of("RM2"), "name", "Hidden room", "parentLocationId", store.toString(),
                    "operatedByOrgUnitId", south.toString(), "locationTypeId", systemType("STOCK_ROOM").toString()))
                    .andExpect(status().isForbidden());

            assertThat(row(back)).as("nothing was written").isEqualTo(before);
            // The regional manager of the unit that answers for the store still sees the back room.
            mvc.perform(get("/api/v1/locations/" + back).header(HttpHeaders.AUTHORIZATION, regional))
                    .andExpect(status().isOk());
        }

        @Test
        @DisplayName("may NOT clear a sub-location's org unit either: leaving a unit takes authority at that unit")
        void leavingAnOrgUnitTakesAuthorityThere() throws Exception {
            UUID back = TestIdentities.location(jdbc, organization, "BK", store, south, "STOCK_ROOM", "HOLD_STOCK");

            // Clearing the unit hands the room back to the store's own - but leaving SOUTH takes authority at SOUTH.
            updateAs(storeManager, back, "operatedByOrgUnitId", null).andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("may NOT give a sub-location an ability its parent lacks - the region that switched SELL off at the store would see it switched back on through a child")
        void cannotGrantAChildWhatTheParentLacks() throws Exception {
            // Found by the plan-25 module audit. The store has HOLD_STOCK (+ whatever the fixture gave it); SELL is not among them.
            jdbc.update("DELETE FROM organization.location_capability WHERE location_id = ? AND capability = 'SELL'", store);
            UUID back = TestIdentities.location(jdbc, organization, "BK", store, null, "STOCK_ROOM", "HOLD_STOCK");
            String before = row(back);

            updateAs(storeManager, back, "capabilities", List.of("HOLD_STOCK", "SELL")).andExpect(status().isForbidden());
            sendJson(storeManager, post("/api/v1/locations"), body("organizationId", organization.toString(),
                    "code", UniqueCode.of("FRT"), "name", "Front", "parentLocationId", store.toString(),
                    "locationTypeId", systemType("STORE").toString(), "capabilities", List.of("HOLD_STOCK", "SELL")))
                    .andExpect(status().isForbidden());
            // What the parent has, the manager may pass on; the regional manager (above the store) may do both.
            updateAs(storeManager, back, "capabilities", List.of("HOLD_STOCK")).andExpect(status().isOk());
            updateAs(regional, back, "capabilities", List.of("HOLD_STOCK", "SELL")).andExpect(status().isOk());
            assertThat(row(back)).isNotEqualTo(before);
        }

        @Test
        @DisplayName("may NOT create an org unit, with or without a new location")
        void cannotCreateOrgUnits() throws Exception {
            sendJson(storeManager, post("/api/v1/locations"), body("organizationId", organization.toString(),
                    "code", UniqueCode.of("NU"), "name", "x", "parentLocationId", store.toString(),
                    "locationTypeId", systemType("STORE").toString(),
                    "newOrgUnit", body("kind", "TEAM", "code", UniqueCode.of("T"), "name", "t")))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("sees a location outside its scope exactly as it sees one that does not exist (404, same code)")
        void outOfScopeLooksAbsent() throws Exception {
            String outOfScope = send(storeManager, get("/api/v1/locations/" + sibling))
                    .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
            String neverExisted = send(storeManager, get("/api/v1/locations/" + UUID.randomUUID()))
                    .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();

            assertThat(json.readTree(outOfScope).get("code").asString())
                    .isEqualTo(json.readTree(neverExisted).get("code").asString()).isEqualTo("LOCATION.NOT_FOUND");
            updateAs(storeManager, sibling, "name", "Hijacked").andExpect(status().isNotFound());
            send(storeManager, post("/api/v1/locations/" + sibling + "/archive")).andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("is refused with the same answer whether a parent they cannot reach exists or not - authority is checked before existence")
        void authorityBeforeExistence() throws Exception {
            var existing = body("organizationId", organization.toString(), "code", UniqueCode.of("E1"), "name", "x",
                    "parentLocationId", sibling.toString(), "locationTypeId", systemType("STORE").toString());
            var missing = body("organizationId", organization.toString(), "code", UniqueCode.of("E2"), "name", "x",
                    "parentLocationId", UUID.randomUUID().toString(), "locationTypeId", systemType("STORE").toString());

            String first = sendJson(storeManager, post("/api/v1/locations"), existing)
                    .andExpect(status().isForbidden()).andReturn().getResponse().getContentAsString();
            String second = sendJson(storeManager, post("/api/v1/locations"), missing)
                    .andExpect(status().isForbidden()).andReturn().getResponse().getContentAsString();

            assertThat(json.readTree(first).get("code").asString()).isEqualTo(json.readTree(second).get("code").asString());
        }

        @Test
        @DisplayName("sees only its own store and what is beneath it in a list")
        void listsOnlyItsOwn() throws Exception {
            var result = send(storeManager, get("/api/v1/organizations/" + organization + "/locations"))
                    .andExpect(status().isOk());

            assertThat(read(result).findValuesAsString("id")).containsExactlyInAnyOrder(store.toString(), back.toString());
        }
    }

    @Nested
    @DisplayName("a regional manager (a grant at the org unit NORTH)")
    class RegionalManager {

        @Test
        @DisplayName("sees every location NORTH operates, and none of SOUTH's")
        void sees() throws Exception {
            var result = send(regional, get("/api/v1/organizations/" + organization + "/locations"))
                    .andExpect(status().isOk());

            assertThat(read(result).findValuesAsString("id"))
                    .containsExactlyInAnyOrder(store.toString(), back.toString(), sibling.toString());
            send(regional, get("/api/v1/locations/" + far)).andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("may move a store within NORTH, retype it, and switch its capabilities - NORTH is its container")
        void restructuresWithinTheRegion() throws Exception {
            updateAs(regional, store, "parentLocationId", sibling.toString()).andExpect(status().isOk());
            updateAs(regional, store, "capabilities", List.of("HOLD_STOCK", "SELL", "RECEIVE")).andExpect(status().isOk());
            updateAs(regional, store, "locationTypeId", systemType("WAREHOUSE").toString()).andExpect(status().isOk());
        }

        @Test
        @DisplayName("may NOT move a store out of NORTH into SOUTH - the destination container is not theirs")
        void cannotMoveAwayFromTheRegion() throws Exception {
            String before = row(store);

            updateAs(regional, store, "operatedByOrgUnitId", south.toString()).andExpect(status().isForbidden());

            assertThat(row(store)).isEqualTo(before);
        }

        @Test
        @DisplayName("may NOT pull a SOUTH store into NORTH - it cannot even see it")
        void cannotPullInAnotherRegionsStore() throws Exception {
            updateAs(regional, far, "operatedByOrgUnitId", north.toString()).andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("may archive a store in NORTH, and create a sub-unit under NORTH, but not a top-level org unit")
        void archivesAndCreatesWithinTheRegion() throws Exception {
            send(regional, post("/api/v1/locations/" + sibling + "/archive")).andExpect(status().isOk());
            sendJson(regional, post("/api/v1/org-units"), body("organizationId", organization.toString(),
                    "code", UniqueCode.of("AREA"), "kind", "AREA", "name", "Area", "parentOrgUnitId", north.toString()))
                    .andExpect(status().isCreated());
            sendJson(regional, post("/api/v1/org-units"), body("organizationId", organization.toString(),
                    "code", UniqueCode.of("TOPU"), "kind", "REGION", "name", "Another region"))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("may create a store in NORTH together with its own new org unit under NORTH")
        void createsStoreWithNewOrgUnit() throws Exception {
            sendJson(regional, post("/api/v1/locations"), body("organizationId", organization.toString(),
                    "code", UniqueCode.of("NEWS"), "name", "New store", "locationTypeId", systemType("STORE").toString(),
                    "newOrgUnit", body("kind", "BRANCH", "code", UniqueCode.of("NB"), "name", "New branch",
                            "parentOrgUnitId", north.toString()))).andExpect(status().isCreated());
        }
    }

    @Nested
    @DisplayName("the far store's manager and the organization admin")
    class OthersAndAdmin {

        @Test
        @DisplayName("a manager of another store cannot reach this one at all")
        void farManagerCannotReachStore() throws Exception {
            send(farManager, get("/api/v1/locations/" + store)).andExpect(status().isNotFound());
            updateAs(farManager, store, "name", "x").andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("an organization admin can restructure anything in the organization")
        void adminCan() throws Exception {
            updateAs(admin, store, "operatedByOrgUnitId", south.toString()).andExpect(status().isOk());
            updateAs(admin, far, "parentLocationId", store.toString()).andExpect(status().isOk());
            send(admin, post("/api/v1/locations/" + sibling + "/archive")).andExpect(status().isOk());
        }

        @Test
        @DisplayName("an admin of another organization can neither see nor change this one's locations")
        void foreignAdminCannot() throws Exception {
            UUID other = TestIdentities.organization(jdbc, "CB");
            String foreignAdmin = admin(other);

            send(foreignAdmin, get("/api/v1/locations/" + store)).andExpect(status().isNotFound());
            updateAs(foreignAdmin, store, "operatedByOrgUnitId", null).andExpect(status().isNotFound());
            assertThat(read(send(foreignAdmin, get("/api/v1/organizations/" + organization + "/locations"))))
                    .isEmpty();
        }
    }
}
