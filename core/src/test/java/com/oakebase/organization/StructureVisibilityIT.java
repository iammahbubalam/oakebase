package com.oakebase.organization;

import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Core plan 29 (shared thread F-012): you can see the places you can act in. Every actor holds <em>only</em> the
 * permissions a test gives it - none of them {@code LOCATION_READ} / {@code ORG_UNIT_READ} unless that is the point
 * - at <em>only</em> the scope given, in an organization seeded with raw SQL (a fixture built by the code under
 * test could agree with a bug). The whole matrix is asserted at once: the lists, and the by-id read of every place
 * for every actor, which must agree with the lists.
 *
 * <pre>
 *   organization O
 *     REGION  R1
 *       AREA  A1                     AREA A2 (a sibling of A1)
 *         BRANCH B1
 *           BRANCH-UNIT BX
 *   shop1  (operated by B1)  ── backroom (operated by BX)
 *   shop2  (operated by A2)
 *   REGION R2 ── shop3 (operated by R2)
 *   organization O2 ── foreign shop
 * </pre>
 */
@DisplayName("who can see which places and org units")
class StructureVisibilityIT extends AbstractLocationHttpIT {

    private UUID org;
    private UUID otherOrg;
    private UUID r1, a1, b1, bx, a2, r2;
    private UUID shop1, backroom, shop2, shop3, foreignShop, transit;

    private final Map<String, String> actors = new LinkedHashMap<>();

    @BeforeEach
    void seed() {
        org = TestIdentities.organization(jdbc, "SV");
        otherOrg = TestIdentities.organization(jdbc, "SW");

        r1 = TestIdentities.orgUnit(jdbc, org, "R1", null);
        a1 = TestIdentities.orgUnit(jdbc, org, "A1", r1);
        b1 = TestIdentities.orgUnit(jdbc, org, "B1", a1);
        bx = TestIdentities.orgUnit(jdbc, org, "BX", b1);
        a2 = TestIdentities.orgUnit(jdbc, org, "A2", r1);
        r2 = TestIdentities.orgUnit(jdbc, org, "R2", null);

        shop1 = TestIdentities.location(jdbc, org, "S1", null, b1, "STORE", "SELL");
        backroom = TestIdentities.location(jdbc, org, "BK", shop1, bx, "STORE", "HOLD_STOCK");
        shop2 = TestIdentities.location(jdbc, org, "S2", null, a2, "STORE", "SELL");
        shop3 = TestIdentities.location(jdbc, org, "S3", null, r2, "STORE", "SELL");
        foreignShop = TestIdentities.location(jdbc, otherOrg, "FS", null, null, "STORE", "SELL");
        // The system "In transit" place every real organization has: a grant at an org unit or a location can never reach it.
        transit = TestIdentities.transitLocation(jdbc, org);

        // Permissions that have nothing to do with the structure: the point is that they still make a place visible.
        actors.put("cashier at shop1", bearer(grant(org, "LOCATION", shop1, "SALES.READ", "SALES.SELL")));
        actors.put("manager of area A1", bearer(grant(org, "ORG_UNIT", a1, "SALES.READ", "INVENTORY.READ")));
        actors.put("regional manager of R1", bearer(grant(org, "ORG_UNIT", r1, "SALES.READ")));
        actors.put("organization-wide, unrelated grant", bearer(grant(org, "ORGANIZATION", org, "CUSTOMER.READ", "SALES.READ")));
        actors.put("organization-wide structure reader", bearer(grant(org, "ORGANIZATION", org,
                "ORGANIZATION.LOCATION_READ", "ORGANIZATION.ORG_UNIT_READ")));
        actors.put("reads shop1, sells at shop2", bearer(grantTwo(org, "LOCATION", shop1, "ORGANIZATION.LOCATION_READ",
                "LOCATION", shop2, "SALES.READ")));
        actors.put("structure reader at shop1 only", bearer(grant(org, "LOCATION", shop1,
                "ORGANIZATION.LOCATION_READ", "ORGANIZATION.ORG_UNIT_READ")));
        actors.put("cashier at another organization's shop", bearer(grant(otherOrg, "LOCATION", foreignShop, "SALES.READ")));
        actors.put("no roles", bearer(TestIdentities.accountWithoutRoles(jdbc)));
        actors.put("admin of another organization", bearer(grant(otherOrg, "ORGANIZATION", otherOrg,
                "ORGANIZATION.LOCATION_READ", "ORGANIZATION.ORG_UNIT_READ")));
        actors.put("super admin", bearer(TestIdentities.superAdmin(jdbc)));
    }

    private UUID grant(UUID accountOrg, String scopeType, UUID scopeId, String... permissions) {
        UUID account = TestIdentities.account(jdbc, "actor", accountOrg);
        UUID role = TestIdentities.role(jdbc, "SV", "Visibility role", accountOrg, permissions);
        TestIdentities.assign(jdbc, account, role, scopeType, scopeId);
        return account;
    }

    /** One account holding one permission at one place and another permission at a second place. */
    private UUID grantTwo(UUID accountOrg, String typeA, UUID scopeA, String permissionA,
                          String typeB, UUID scopeB, String permissionB) {
        UUID account = TestIdentities.account(jdbc, "actor", accountOrg);
        TestIdentities.assign(jdbc, account, TestIdentities.role(jdbc, "SV", "Role A", accountOrg, permissionA), typeA, scopeA);
        TestIdentities.assign(jdbc, account, TestIdentities.role(jdbc, "SV", "Role B", accountOrg, permissionB), typeB, scopeB);
        return account;
    }

    private String bearer(UUID account) {
        return "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    private Set<UUID> ids(String actor, String path) throws Exception {
        Set<UUID> found = new TreeSet<>();
        // A list that answered with an error body would otherwise read as "sees nothing" and pass every
        // "sees nothing" row for the wrong reason.
        var tree = read(send(actors.get(actor), get(path)).andExpect(status().isOk()));
        assertThat(tree.isArray()).as("%s: %s is a JSON array", actor, path).isTrue();
        tree.findValuesAsString("id").forEach(id -> found.add(UUID.fromString(id)));
        return found;
    }

    private Set<UUID> locationsSeenBy(String actor) throws Exception {
        return ids(actor, "/api/v1/organizations/" + org + "/locations");
    }

    private Set<UUID> unitsSeenBy(String actor) throws Exception {
        return ids(actor, "/api/v1/organizations/" + org + "/org-units");
    }

    private int statusOf(String actor, String path) throws Exception {
        return send(actors.get(actor), get(path)).andReturn().getResponse().getStatus();
    }

    private static Set<UUID> setOf(UUID... ids) {
        return new TreeSet<>(Set.of(ids));
    }

    @Test
    @DisplayName("every actor sees exactly the places their grants reach - and the org units on the chain above them")
    void visibilityMatrix() throws Exception {
        Map<String, Set<UUID>> expectedLocations = new LinkedHashMap<>();
        expectedLocations.put("cashier at shop1", setOf(shop1, backroom));
        expectedLocations.put("manager of area A1", setOf(shop1, backroom));
        expectedLocations.put("regional manager of R1", setOf(shop1, backroom, shop2));
        expectedLocations.put("organization-wide, unrelated grant", setOf());
        expectedLocations.put("organization-wide structure reader", setOf(shop1, backroom, shop2, shop3));
        expectedLocations.put("reads shop1, sells at shop2", setOf(shop1, backroom, shop2));
        expectedLocations.put("structure reader at shop1 only", setOf(shop1, backroom));
        expectedLocations.put("cashier at another organization's shop", setOf());
        expectedLocations.put("no roles", setOf());
        expectedLocations.put("admin of another organization", setOf());
        expectedLocations.put("super admin", setOf(shop1, backroom, shop2, shop3));

        Map<String, Set<UUID>> expectedUnits = new LinkedHashMap<>();
        expectedUnits.put("cashier at shop1", setOf(r1, a1, b1, bx));          // the chain of shop1 and of its back room
        expectedUnits.put("manager of area A1", setOf(r1, a1, b1, bx));        // the unit, beneath it, and above it - never A2
        expectedUnits.put("regional manager of R1", setOf(r1, a1, b1, bx, a2)); // the whole region, never R2
        expectedUnits.put("organization-wide, unrelated grant", setOf());
        expectedUnits.put("organization-wide structure reader", setOf(r1, a1, b1, bx, a2, r2));
        expectedUnits.put("reads shop1, sells at shop2", setOf(r1, a1, b1, bx, a2));
        expectedUnits.put("structure reader at shop1 only", setOf(r1, a1, b1, bx));
        expectedUnits.put("cashier at another organization's shop", setOf());
        expectedUnits.put("no roles", setOf());
        expectedUnits.put("admin of another organization", setOf());
        expectedUnits.put("super admin", setOf(r1, a1, b1, bx, a2, r2));

        Map<String, Set<UUID>> actualLocations = new LinkedHashMap<>();
        Map<String, Set<UUID>> actualUnits = new LinkedHashMap<>();
        for (String actor : expectedLocations.keySet()) {
            actualLocations.put(actor, locationsSeenBy(actor));
            actualUnits.put(actor, unitsSeenBy(actor));
        }
        assertThat(actualLocations).as("locations in the list").isEqualTo(expectedLocations);
        actualLocations.forEach((actor, seen) ->
                assertThat(seen).as("%s must never be shown the system In-transit place", actor).doesNotContain(transit));
        assertThat(actualUnits).as("org units in the list").isEqualTo(expectedUnits);
    }

    @Test
    @DisplayName("the by-id read agrees with the list for every actor and every place: 200 where listed, the unknown id's 404 elsewhere")
    void byIdAgreesWithTheList() throws Exception {
        Set<UUID> allLocations = setOf(shop1, backroom, shop2, shop3, foreignShop);
        Set<UUID> allUnits = setOf(r1, a1, b1, bx, a2, r2);
        for (String actor : actors.keySet()) {
            Set<UUID> listedLocations = locationsSeenBy(actor);
            Set<UUID> listedUnits = unitsSeenBy(actor);
            for (UUID location : allLocations) {
                int expected = listedLocations.contains(location) ? 200 : 404;
                // The foreign shop is another organization's: only that organization's own reader or a super admin may read it.
                if (location.equals(foreignShop)) {
                    // Visible to whoever reads or acts in that other organization, and to a super admin; nobody else.
                    expected = Set.of("admin of another organization", "cashier at another organization's shop",
                            "super admin").contains(actor) ? 200 : 404;
                }
                assertThat(statusOf(actor, "/api/v1/locations/" + location))
                        .as("%s reading location %s", actor, location).isEqualTo(expected);
            }
            for (UUID unit : allUnits) {
                assertThat(statusOf(actor, "/api/v1/org-units/" + unit))
                        .as("%s reading org unit %s", actor, unit).isEqualTo(listedUnits.contains(unit) ? 200 : 404);
            }
        }
    }

    @Test
    @DisplayName("a place nobody may see answers exactly like an id that does not exist, and the refusal is audited (rule 16)")
    void invisibleLooksLikeUnknown() throws Exception {
        String cashier = actors.get("cashier at shop1");
        var unseen = send(cashier, get("/api/v1/locations/" + shop3)).andReturn().getResponse();
        var unknown = send(cashier, get("/api/v1/locations/" + UUID.randomUUID())).andReturn().getResponse();

        assertThat(unseen.getStatus()).isEqualTo(unknown.getStatus()).isEqualTo(404);
        var unseenBody = json.readTree(unseen.getContentAsString());
        var unknownBody = json.readTree(unknown.getContentAsString());
        assertThat(unseenBody.get("code")).isEqualTo(unknownBody.get("code"));
        // Same shape too: the same set of fields, so nothing in the body tells the two apart but the id it echoes.
        assertThat(unseenBody.propertyNames()).containsExactlyInAnyOrderElementsOf(unknownBody.propertyNames());

        Long audited = jdbc.queryForObject(
                "SELECT count(*) FROM platform.audit_log WHERE action = 'SECURITY.PERMISSION_DENIED' AND entity_id = ?",
                Long.class, shop3);
        assertThat(audited).isEqualTo(1);
    }

    @Test
    @DisplayName("seeing a place is not managing it: every structure write by someone who only acts there is the ordinary 403, never a free pass or a hidden place")
    void visibleIsReadOnly() throws Exception {
        String cashier = actors.get("cashier at shop1");
        String areaManager = actors.get("manager of area A1");

        // Location: update, archive and activate - all visible to the cashier now, none theirs to do.
        sendJson(cashier, put("/api/v1/locations/" + shop1), etag("location", shop1), updateBody(shop1, "name", "Renamed"))
                .andExpect(status().isForbidden());
        send(cashier, post("/api/v1/locations/" + shop1 + "/archive")).andExpect(status().isForbidden());
        send(cashier, post("/api/v1/locations/" + shop1 + "/activate")).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT name FROM organization.location WHERE id = ?", String.class, shop1))
                .isNotEqualTo("Renamed");
        assertThat(jdbc.queryForObject("SELECT status FROM organization.location WHERE id = ?", String.class, shop1))
                .isEqualTo("ACTIVE");

        // Org unit: the region above the area manager became visible through the chain; it is still not theirs to touch.
        sendJson(areaManager, put("/api/v1/org-units/" + r1), etag("org_unit", r1),
                body("kind", "REGION", "name", "Hijacked region")).andExpect(status().isForbidden());
        send(areaManager, post("/api/v1/org-units/" + r1 + "/archive")).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT name FROM organization.org_unit WHERE id = ?", String.class, r1))
                .isNotEqualTo("Hijacked region");

        // A place they cannot see at all is still a hidden 404, also on a write.
        sendJson(cashier, put("/api/v1/locations/" + shop3), etag("location", shop3), updateBody(shop3, "name", "Nope"))
                .andExpect(status().isNotFound());
    }
}
