package com.oakebase.organization;

import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The location endpoints end to end (core plan 25): create (with an org unit made in the same call), read,
 * list, update, archive, activate, and every business rule that refuses.
 *
 * <p>Who may do what is {@link ContainerAuthorityIT}; here the caller is an organization-wide admin so the
 * rules under test are the location's own.
 */
@DisplayName("location API")
class LocationApiIT extends AbstractLocationHttpIT {

    private UUID organization;
    private String admin;

    @BeforeEach
    void setUp() {
        organization = TestIdentities.organization(jdbc, "LA");
        admin = admin(organization);
    }

    private org.springframework.test.web.servlet.ResultActions createStore(String code, Object... more)
            throws Exception {
        Object[] pairs = new Object[more.length + 8];
        pairs[0] = "organizationId";
        pairs[1] = organization.toString();
        pairs[2] = "code";
        pairs[3] = code;
        pairs[4] = "name";
        pairs[5] = "Store " + code;
        pairs[6] = "locationTypeId";
        pairs[7] = systemType("STORE").toString();
        System.arraycopy(more, 0, pairs, 8, more.length);
        return sendJson(admin, post("/api/v1/locations"), body(pairs));
    }

    private UUID storeId(String code) throws Exception {
        return idOf(createStore(code).andExpect(status().isCreated()));
    }

    private String errorCode(org.springframework.test.web.servlet.ResultActions result) throws Exception {
        return read(result).get("code").asString();
    }

    private long auditCount(String action, UUID entity) {
        return jdbc.queryForObject("SELECT count(*) FROM platform.audit_log WHERE action = ? AND entity_id = ?",
                Long.class, action, entity);
    }

    @Nested
    @DisplayName("create")
    class Create {

        @Test
        @DisplayName("a store with its org unit in one call: capabilities come from the type, the org unit operates it, both are audited")
        void storeWithNewOrgUnit() throws Exception {
            var result = createStore(UniqueCode.of("GUL"), "newOrgUnit",
                    body("kind", "BRANCH", "code", UniqueCode.of("GU"), "name", "Gulshan Branch"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.usage").value("INTERNAL"))
                    .andExpect(jsonPath("$.typeCode").value("STORE"))
                    .andExpect(jsonPath("$.capabilities.length()").value(3))
                    .andExpect(jsonPath("$.status").value("ACTIVE"));
            JsonNode view = read(result);
            UUID id = UUID.fromString(view.get("id").asString());
            UUID unit = UUID.fromString(view.get("operatedByOrgUnitId").asString());

            assertThat(view.get("effectiveOrgUnitId").asString()).isEqualTo(unit.toString());
            assertThat(etagOf(result)).isEqualTo("\"0\"");
            assertThat(result.andReturn().getResponse().getHeader(HttpHeaders.LOCATION)).endsWith("/locations/" + id);
            assertThat(jdbc.queryForObject("SELECT kind FROM organization.org_unit WHERE id = ?", String.class, unit))
                    .isEqualTo("BRANCH");
            assertThat(auditCount("LOCATION.CREATED", id)).isEqualTo(1);
            assertThat(auditCount("ORG_UNIT.CREATED", unit)).isEqualTo(1);
        }

        @Test
        @DisplayName("a company without org units creates a location with neither")
        void withoutOrgUnits() throws Exception {
            createStore(UniqueCode.of("SOLO"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.operatedByOrgUnitId").doesNotExist())
                    .andExpect(jsonPath("$.effectiveOrgUnitId").doesNotExist());
        }

        @Test
        @DisplayName("capabilities sent override the type's defaults")
        void explicitCapabilities() throws Exception {
            createStore(UniqueCode.of("CAP"), "capabilities", List.of("SELL"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.capabilities.length()").value(1))
                    .andExpect(jsonPath("$.capabilities[0]").value("SELL"));
        }

        @Test
        @DisplayName("a sub-location sits under its parent and inherits its org unit")
        void subLocation() throws Exception {
            UUID unit = TestIdentities.orgUnit(jdbc, organization, "U", null);
            UUID store = idOf(createStore(UniqueCode.of("P"), "operatedByOrgUnitId", unit.toString())
                    .andExpect(status().isCreated()));

            var back = sendJson(admin, post("/api/v1/locations"), body(
                    "organizationId", organization.toString(), "code", UniqueCode.of("BK"), "name", "Back room",
                    "parentLocationId", store.toString(), "locationTypeId", systemType("STOCK_ROOM").toString()))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.parentLocationId").value(store.toString()))
                    .andExpect(jsonPath("$.capabilities[0]").value("HOLD_STOCK"));

            assertThat(read(back).get("effectiveOrgUnitId").asString()).isEqualTo(unit.toString());
        }

        @Test
        @DisplayName("an existing org unit and a new one together are refused")
        void oneOrgUnitChoice() throws Exception {
            UUID unit = TestIdentities.orgUnit(jdbc, organization, "U", null);

            var result = createStore(UniqueCode.of("TWO"), "operatedByOrgUnitId", unit.toString(),
                    "newOrgUnit", body("kind", "X", "code", UniqueCode.of("N"), "name", "n"))
                    .andExpect(status().isBadRequest());
            assertThat(errorCode(result)).isEqualTo("LOCATION.ONE_ORG_UNIT_CHOICE");
        }

        @Test
        @DisplayName("a code used twice in one organization is refused; the same code in another is allowed")
        void codeUniquePerOrganization() throws Exception {
            String code = UniqueCode.of("DUP");
            createStore(code).andExpect(status().isCreated());

            assertThat(errorCode(createStore(code).andExpect(status().isConflict()))).isEqualTo("LOCATION.CODE_TAKEN");

            UUID other = TestIdentities.organization(jdbc, "LB");
            sendJson(admin(other), post("/api/v1/locations"), body(
                    "organizationId", other.toString(), "code", code, "name", "Same code, other company",
                    "locationTypeId", systemType("STORE").toString())).andExpect(status().isCreated());
        }

        @Test
        @DisplayName("a type of another company, an archived type and an unknown type all read as not found")
        void unusableTypes() throws Exception {
            UUID other = TestIdentities.organization(jdbc, "LC");
            UUID foreignType = jdbc.queryForObject("""
                    INSERT INTO organization.location_type (organization_id, code, name) VALUES (?, 'THEIRS', 'Theirs')
                    RETURNING id
                    """, UUID.class, other);
            UUID archivedType = jdbc.queryForObject("""
                    INSERT INTO organization.location_type (organization_id, code, name, status)
                    VALUES (?, 'OLD', 'Old', 'ARCHIVED') RETURNING id
                    """, UUID.class, organization);

            for (UUID type : List.of(foreignType, archivedType, UUID.randomUUID())) {
                var result = sendJson(admin, post("/api/v1/locations"), body(
                        "organizationId", organization.toString(), "code", UniqueCode.of("T"), "name", "x",
                        "locationTypeId", type.toString())).andExpect(status().isNotFound());
                assertThat(errorCode(result)).isEqualTo("LOCATION_TYPE.NOT_FOUND");
            }
        }

        @Test
        @DisplayName("an archived parent and the system location as a parent are refused")
        void unusableParents() throws Exception {
            UUID archived = TestIdentities.location(jdbc, organization, "AR", null, null, "STORE");
            jdbc.update("UPDATE organization.location SET status = 'ARCHIVED' WHERE id = ?", archived);
            UUID transit = TestIdentities.transitLocation(jdbc, organization);

            assertThat(errorCode(createStore(UniqueCode.of("C1"), "parentLocationId", archived.toString())
                    .andExpect(status().isConflict()))).isEqualTo("LOCATION.PARENT_INACTIVE");
            assertThat(errorCode(createStore(UniqueCode.of("C2"), "parentLocationId", transit.toString())
                    .andExpect(status().isConflict()))).isEqualTo("LOCATION.IS_SYSTEM");
        }

        @Test
        @DisplayName("a parent from another organization is refused: 404 for a super admin, 403 for an admin who has no authority there - never a hint that it exists")
        void foreignParent() throws Exception {
            UUID other = TestIdentities.organization(jdbc, "LD");
            UUID foreign = TestIdentities.location(jdbc, other, "F", null, null, "STORE");

            assertThat(errorCode(sendJson(superAdmin(), post("/api/v1/locations"), body(
                    "organizationId", organization.toString(), "code", UniqueCode.of("FP"), "name", "x",
                    "parentLocationId", foreign.toString(), "locationTypeId", systemType("STORE").toString()))
                    .andExpect(status().isNotFound()))).isEqualTo("LOCATION.NOT_FOUND");
            createStore(UniqueCode.of("FQ"), "parentLocationId", foreign.toString())
                    .andExpect(status().isForbidden());
            createStore(UniqueCode.of("FR"), "parentLocationId", UUID.randomUUID().toString())
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("nesting stops at 12 levels")
        void depthLimit() throws Exception {
            UUID parent = null;
            for (int level = 1; level <= 12; level++) {
                parent = TestIdentities.location(jdbc, organization, "D", parent, null, "STORE");
            }

            assertThat(errorCode(createStore(UniqueCode.of("DEEP"), "parentLocationId", parent.toString())
                    .andExpect(status().isConflict()))).isEqualTo("LOCATION.TOO_DEEP");
        }

        @Test
        @DisplayName("an archived or unknown organization is refused alike")
        void inactiveOrganization() throws Exception {
            UUID archivedOrg = TestIdentities.organization(jdbc, "LE");
            String adminOfArchived = admin(archivedOrg);
            jdbc.update("UPDATE organization.organization SET status = 'ARCHIVED' WHERE id = ?", archivedOrg);

            var result = sendJson(adminOfArchived, post("/api/v1/locations"), body(
                    "organizationId", archivedOrg.toString(), "code", UniqueCode.of("X"), "name", "x",
                    "locationTypeId", systemType("STORE").toString())).andExpect(status().isConflict());
            assertThat(errorCode(result)).isEqualTo("LOCATION.ORGANIZATION_INACTIVE");
        }

        @Test
        @DisplayName("a retried create with the same Idempotency-Key makes one location and one org unit")
        void idempotent() throws Exception {
            String key = UUID.randomUUID().toString();
            var unitBody = body("kind", "BRANCH", "code", UniqueCode.of("IU"), "name", "Idem unit");
            String code = UniqueCode.of("IDEM");
            var request = body("organizationId", organization.toString(), "code", code, "name", "Idem",
                    "locationTypeId", systemType("STORE").toString(), "newOrgUnit", unitBody);

            UUID first = idOf(sendJson(admin, post("/api/v1/locations").header("Idempotency-Key", key), request)
                    .andExpect(status().isCreated()));
            UUID second = idOf(sendJson(admin, post("/api/v1/locations").header("Idempotency-Key", key), request)
                    .andExpect(status().isCreated()));

            assertThat(second).isEqualTo(first);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM organization.location WHERE code = ? AND organization_id = ?",
                    Integer.class, code, organization)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM organization.org_unit WHERE code = ?",
                    Integer.class, unitBody.get("code"))).isEqualTo(1);
        }
    }

    @Nested
    @DisplayName("read and list")
    class ReadAndList {

        @Test
        @DisplayName("GET returns the location with an ETag; an unknown id is 404")
        void readsOne() throws Exception {
            UUID id = storeId(UniqueCode.of("RD"));

            var result = send(admin, get("/api/v1/locations/" + id)).andExpect(status().isOk());
            assertThat(etagOf(result)).isEqualTo("\"0\"");
            send(admin, get("/api/v1/locations/" + UUID.randomUUID()))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("LOCATION.NOT_FOUND"));
        }

        @Test
        @DisplayName("list filters by type, capability, parent, status and text, ordered by code, never showing the system location")
        void listFilters() throws Exception {
            TestIdentities.transitLocation(jdbc, organization);
            UUID unit = TestIdentities.orgUnit(jdbc, organization, "U", null);
            UUID storeA = TestIdentities.location(jdbc, organization, "AAA", null, unit, "STORE", "SELL", "HOLD_STOCK");
            UUID roomA = TestIdentities.location(jdbc, organization, "AAB", storeA, null, "STOCK_ROOM", "HOLD_STOCK");
            UUID stockLocation = TestIdentities.location(jdbc, organization, "ZZZ", null, null, "WAREHOUSE", "HOLD_STOCK");
            jdbc.update("UPDATE organization.location SET status = 'ARCHIVED' WHERE id = ?", stockLocation);
            String url = "/api/v1/organizations/" + organization + "/locations";

            assertThat(codes(send(admin, get(url)))).hasSize(3).isSorted();
            assertThat(ids(send(admin, get(url + "?locationTypeId=" + systemType("STOCK_ROOM"))))).containsExactly(roomA);
            assertThat(ids(send(admin, get(url + "?capability=SELL")))).containsExactly(storeA);
            assertThat(ids(send(admin, get(url + "?parentLocationId=" + storeA)))).containsExactly(roomA);
            assertThat(ids(send(admin, get(url + "?status=ARCHIVED")))).containsExactly(stockLocation);
            assertThat(ids(send(admin, get(url).param("q", "zzz")))).containsExactly(stockLocation);
            assertThat(ids(send(admin, get(url).param("q", "location aab")))).containsExactly(roomA);
        }

        private List<UUID> ids(org.springframework.test.web.servlet.ResultActions result) throws Exception {
            return nodes(result).stream().map(node -> UUID.fromString(node.get("id").asString())).toList();
        }

        private List<String> codes(org.springframework.test.web.servlet.ResultActions result) throws Exception {
            return nodes(result).stream().map(node -> node.get("code").asString()).toList();
        }

        private List<JsonNode> nodes(org.springframework.test.web.servlet.ResultActions result) throws Exception {
            result.andExpect(status().isOk());
            JsonNode array = read(result);
            java.util.ArrayList<JsonNode> nodes = new java.util.ArrayList<>();
            array.forEach(nodes::add);
            return nodes;
        }
    }

    @Nested
    @DisplayName("update")
    class Update {

        @Test
        @DisplayName("PUT changes details with a matching If-Match, bumps the version and audits the rename")
        void renames() throws Exception {
            UUID id = storeId(UniqueCode.of("UP"));

            var result = sendJson(admin, put("/api/v1/locations/" + id), "\"0\"",
                    updateBody(id, "name", "Renamed Store")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.name").value("Renamed Store"));

            assertThat(etagOf(result)).isEqualTo("\"1\"");
            assertThat(auditCount("LOCATION.UPDATED", id)).isEqualTo(1);
            assertThat(auditCount("LOCATION.MOVED", id)).isZero();
            assertThat(auditCount("LOCATION.CAPABILITIES_CHANGED", id)).isZero();
        }

        @Test
        @DisplayName("a missing If-Match is 428 and a stale one is 412")
        void versionRules() throws Exception {
            UUID id = storeId(UniqueCode.of("VR"));

            sendJson(admin, put("/api/v1/locations/" + id), updateBody(id)).andExpect(status().isPreconditionRequired());
            sendJson(admin, put("/api/v1/locations/" + id), "\"0\"", updateBody(id, "name", "First"))
                    .andExpect(status().isOk());
            sendJson(admin, put("/api/v1/locations/" + id), "\"0\"", updateBody(id, "name", "Second"))
                    .andExpect(status().isPreconditionFailed());
        }

        @Test
        @DisplayName("moving to another parent and org unit, and switching capabilities, are each audited; the effective org unit follows")
        void movesAndSwitches() throws Exception {
            UUID north = TestIdentities.orgUnit(jdbc, organization, "N", null);
            UUID south = TestIdentities.orgUnit(jdbc, organization, "S", null);
            UUID mall = TestIdentities.location(jdbc, organization, "MALL", null, north, "OFFICE");
            UUID store = idOf(createStore(UniqueCode.of("MV"), "operatedByOrgUnitId", south.toString())
                    .andExpect(status().isCreated()));

            var moved = sendJson(admin, put("/api/v1/locations/" + store), "\"0\"", updateBody(store,
                    "parentLocationId", mall.toString(), "operatedByOrgUnitId", null,
                    "capabilities", List.of("HOLD_STOCK")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.parentLocationId").value(mall.toString()))
                    .andExpect(jsonPath("$.operatedByOrgUnitId").doesNotExist())
                    .andExpect(jsonPath("$.capabilities.length()").value(1));

            assertThat(read(moved).get("effectiveOrgUnitId").asString()).isEqualTo(north.toString());
            assertThat(auditCount("LOCATION.MOVED", store)).isEqualTo(1);
            assertThat(auditCount("LOCATION.CAPABILITIES_CHANGED", store)).isEqualTo(1);
            String movedPayload = jdbc.queryForObject("""
                    SELECT after_state::text FROM platform.audit_log WHERE action = 'LOCATION.MOVED' AND entity_id = ?
                    """, String.class, store);
            assertThat(movedPayload).contains(mall.toString()).contains(south.toString());
        }

        @Test
        @DisplayName("retyping keeps the capabilities - a type's defaults are copied once, at creation")
        void retypeKeepsCapabilities() throws Exception {
            UUID id = storeId(UniqueCode.of("RT"));

            sendJson(admin, put("/api/v1/locations/" + id), "\"0\"",
                    updateBody(id, "locationTypeId", systemType("OFFICE").toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.typeCode").value("OFFICE"))
                    .andExpect(jsonPath("$.capabilities.length()").value(3));
            assertThat(auditCount("LOCATION.UPDATED", id)).isEqualTo(1);
        }

        @Test
        @DisplayName("placing a location inside itself or inside its own sub-location is refused, and nothing is written")
        void noLoops() throws Exception {
            UUID top = TestIdentities.location(jdbc, organization, "T", null, null, "STORE");
            UUID child = TestIdentities.location(jdbc, organization, "C", top, null, "STORE");
            UUID grandchild = TestIdentities.location(jdbc, organization, "G", child, null, "STORE");

            for (UUID bad : List.of(top, child, grandchild)) {
                var result = sendJson(admin, put("/api/v1/locations/" + top), etag("location", top),
                        updateBody(top, "parentLocationId", bad.toString())).andExpect(status().isConflict());
                assertThat(errorCode(result)).isEqualTo("LOCATION.PARENT_LOOP");
            }
            assertThat(jdbc.queryForObject("SELECT parent_location_id FROM organization.location WHERE id = ?",
                    UUID.class, top)).isNull();
        }

        @Test
        @DisplayName("moving a deep subtree under a deep parent is refused when the whole subtree would exceed 12 levels")
        void subtreeDepth() throws Exception {
            UUID deepParent = null;
            for (int level = 1; level <= 8; level++) {
                deepParent = TestIdentities.location(jdbc, organization, "P", deepParent, null, "STORE");
            }
            UUID root = TestIdentities.location(jdbc, organization, "R", null, null, "STORE");
            UUID below = root;
            for (int level = 2; level <= 5; level++) {
                below = TestIdentities.location(jdbc, organization, "Q", below, null, "STORE");
            }

            var result = sendJson(admin, put("/api/v1/locations/" + root), etag("location", root),
                    updateBody(root, "parentLocationId", deepParent.toString())).andExpect(status().isConflict());
            assertThat(errorCode(result)).isEqualTo("LOCATION.TOO_DEEP");
        }

        @Test
        @DisplayName("an unknown org unit, or one of another company, is refused: 404 for someone who may see everything, 403 for an admin who has no authority there - the same answer either way")
        void unusableOrgUnit() throws Exception {
            UUID id = storeId(UniqueCode.of("OU"));
            UUID other = TestIdentities.organization(jdbc, "LF");
            UUID foreignUnit = TestIdentities.orgUnit(jdbc, other, "FU", null);

            for (UUID unit : List.of(foreignUnit, UUID.randomUUID())) {
                var updated = updateBody(id, "operatedByOrgUnitId", unit.toString());
                var superResult = sendJson(superAdmin(), put("/api/v1/locations/" + id), etag("location", id), updated)
                        .andExpect(status().isNotFound());
                assertThat(errorCode(superResult)).isEqualTo("ORG_UNIT.NOT_FOUND");
                sendJson(admin, put("/api/v1/locations/" + id), etag("location", id), updated)
                        .andExpect(status().isForbidden());
            }
        }
    }

    @Nested
    @DisplayName("archive and activate")
    class Lifecycle {

        @Test
        @DisplayName("a location with active sub-locations cannot be archived; once they are, it can, and it can come back")
        void archiveAndActivate() throws Exception {
            UUID store = TestIdentities.location(jdbc, organization, "S", null, null, "STORE");
            UUID room = TestIdentities.location(jdbc, organization, "R", store, null, "STOCK_ROOM");

            assertThat(errorCode(send(admin, post("/api/v1/locations/" + store + "/archive"))
                    .andExpect(status().isConflict()))).isEqualTo("LOCATION.HAS_ACTIVE_CHILDREN");

            send(admin, post("/api/v1/locations/" + room + "/archive")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("ARCHIVED"));
            send(admin, post("/api/v1/locations/" + store + "/archive")).andExpect(status().isOk());
            assertThat(auditCount("LOCATION.ARCHIVED", store)).isEqualTo(1);

            assertThat(errorCode(send(admin, post("/api/v1/locations/" + room + "/activate"))
                    .andExpect(status().isConflict()))).isEqualTo("LOCATION.PARENT_INACTIVE");
            send(admin, post("/api/v1/locations/" + store + "/activate")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("ACTIVE"));
            send(admin, post("/api/v1/locations/" + room + "/activate")).andExpect(status().isOk());
            assertThat(auditCount("LOCATION.ACTIVATED", store)).isEqualTo(1);
        }

        @Test
        @DisplayName("an archived location cannot be edited; archiving twice is refused")
        void archivedIsReadOnly() throws Exception {
            UUID id = storeId(UniqueCode.of("AR"));
            send(admin, post("/api/v1/locations/" + id + "/archive")).andExpect(status().isOk());

            sendJson(admin, put("/api/v1/locations/" + id), etag("location", id), updateBody(id, "name", "Nope"))
                    .andExpect(status().isConflict());
            send(admin, post("/api/v1/locations/" + id + "/archive")).andExpect(status().isConflict());
        }

        /**
         * The audit once deleted {@code LocationService.activate}'s organization guard and the suite stayed
         * green: without it a location could become live inside a company that is not, and every downstream
         * scope check would silently accept it.
         */
        @Test
        @DisplayName("a location cannot be activated under an archived organization")
        void cannotActivateUnderAnArchivedOrganization() throws Exception {
            UUID store = TestIdentities.location(jdbc, organization, "S", null, null, "STORE");
            jdbc.update("UPDATE organization.location SET status = 'ARCHIVED' WHERE id = ?", store);
            jdbc.update("UPDATE organization.organization SET status = 'ARCHIVED' WHERE id = ?", organization);

            assertThat(errorCode(send(admin, post("/api/v1/locations/" + store + "/activate"))
                    .andExpect(status().isConflict()))).isEqualTo("LOCATION.ORGANIZATION_INACTIVE");
            assertThat(jdbc.queryForObject("SELECT status FROM organization.location WHERE id = ?",
                    String.class, store)).as("still archived").isEqualTo("ARCHIVED");
        }

        @Test
        @DisplayName("activating under an archived org unit is refused")
        void activateUnderArchivedOrgUnit() throws Exception {
            UUID unit = TestIdentities.orgUnit(jdbc, organization, "U", null);
            UUID store = TestIdentities.location(jdbc, organization, "S", null, unit, "STORE");
            jdbc.update("UPDATE organization.location SET status = 'ARCHIVED' WHERE id = ?", store);
            jdbc.update("UPDATE organization.org_unit SET status = 'ARCHIVED' WHERE id = ?", unit);

            assertThat(errorCode(send(admin, post("/api/v1/locations/" + store + "/activate"))
                    .andExpect(status().isConflict()))).isEqualTo("ORG_UNIT.INACTIVE");
        }
    }

    @Nested
    @DisplayName("the system In transit location")
    class SystemLocation {

        @Test
        @DisplayName("is never listed, and cannot be edited, retyped, re-capabilitied or archived")
        void immutable() throws Exception {
            UUID transit = TestIdentities.transitLocation(jdbc, organization);

            assertThat(read(send(admin, get("/api/v1/organizations/" + organization + "/locations")))).isEmpty();
            send(admin, get("/api/v1/locations/" + transit)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.usage").value("TRANSIT")).andExpect(jsonPath("$.typeCode").doesNotExist());
            send(admin, post("/api/v1/locations/" + transit + "/archive")).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("LOCATION.IS_SYSTEM"));
            sendJson(admin, put("/api/v1/locations/" + transit), etag("location", transit), body(
                    "name", "Renamed", "locationTypeId", systemType("STORE").toString(),
                    "capabilities", List.of("SELL"))).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("LOCATION.IS_SYSTEM"));
        }
    }

    @Nested
    @DisplayName("the organization")
    class OrganizationEdges {

        @Test
        @DisplayName("creating an organization makes its In transit location, able to hold stock, in the same transaction")
        void organizationCreationMakesTransit() throws Exception {
            String code = UniqueCode.of("NEW");
            var created = sendJson(superAdmin(), post("/api/v1/organizations"), body(
                    "code", code, "name", "New Company", "baseCurrency", "BDT", "fiscalYearStartMonth", 7,
                    "timezone", "Asia/Dhaka")).andExpect(status().isCreated());
            UUID organizationId = idOf(created);

            List<String> capabilities = jdbc.queryForList("""
                    SELECT c.capability FROM organization.location l
                    JOIN organization.location_capability c ON c.location_id = l.id
                    WHERE l.organization_id = ? AND l.usage = 'TRANSIT' AND l.code = 'SYS-TRANSIT'
                    """, String.class, organizationId);
            assertThat(capabilities).containsExactly("HOLD_STOCK");
        }

        @Test
        @DisplayName("an organization with active locations or org units cannot be archived")
        void archiveGuards() throws Exception {
            UUID other = TestIdentities.organization(jdbc, "LG");
            UUID unit = TestIdentities.orgUnit(jdbc, other, "U", null);
            UUID store = TestIdentities.location(jdbc, other, "S", null, null, "STORE");

            send(superAdmin(), post("/api/v1/organizations/" + other + "/archive")).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ORGANIZATION.HAS_ACTIVE_LOCATIONS"));
            jdbc.update("UPDATE organization.location SET status = 'ARCHIVED' WHERE id = ?", store);
            send(superAdmin(), post("/api/v1/organizations/" + other + "/archive")).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ORGANIZATION.HAS_ACTIVE_ORG_UNITS"));
            jdbc.update("UPDATE organization.org_unit SET status = 'ARCHIVED' WHERE id = ?", unit);
            send(superAdmin(), post("/api/v1/organizations/" + other + "/archive")).andExpect(status().isOk());
        }
    }
}
