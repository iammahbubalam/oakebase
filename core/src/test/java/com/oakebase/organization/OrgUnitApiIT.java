package com.oakebase.organization;

import com.oakebase.organization.internal.permission.OrganizationPermission;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The org unit endpoints end to end (core plan 25): who is responsible - regions, areas, departments. */
@DisplayName("org unit API")
class OrgUnitApiIT extends AbstractLocationHttpIT {

    private UUID organization;
    private String admin;

    @BeforeEach
    void setUp() {
        organization = TestIdentities.organization(jdbc, "OA");
        admin = admin(organization);
    }

    private ResultActions create(String code, UUID parent) throws Exception {
        return sendJson(admin, post("/api/v1/org-units"), body("organizationId", organization.toString(),
                "code", code, "kind", "AREA", "name", "Area " + code,
                "parentOrgUnitId", parent == null ? null : parent.toString()));
    }

    private ResultActions update(String caller, UUID unit, String name, UUID parent) throws Exception {
        return sendJson(caller, put("/api/v1/org-units/" + unit), etag("org_unit", unit),
                body("kind", "AREA", "name", name, "parentOrgUnitId", parent == null ? null : parent.toString()));
    }

    private String errorCode(ResultActions result) throws Exception {
        return read(result).get("code").asString();
    }

    private long auditCount(String action, UUID entity) {
        return jdbc.queryForObject("SELECT count(*) FROM platform.audit_log WHERE action = ? AND entity_id = ?",
                Long.class, action, entity);
    }

    @Test
    @DisplayName("creates a top-level org unit and a child, with an ETag, a Location header and an audit entry")
    void creates() throws Exception {
        var top = create(UniqueCode.of("REG"), null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("AREA")).andExpect(jsonPath("$.parentOrgUnitId").doesNotExist());
        UUID region = idOf(top);
        assertThat(etagOf(top)).isEqualTo("\"0\"");

        create(UniqueCode.of("ARE"), region).andExpect(status().isCreated())
                .andExpect(jsonPath("$.parentOrgUnitId").value(region.toString()));
        assertThat(auditCount("ORG_UNIT.CREATED", region)).isEqualTo(1);
    }

    @Test
    @DisplayName("a code used twice in one organization is refused; the same code in another is allowed")
    void codeUnique() throws Exception {
        String code = UniqueCode.of("DUP");
        create(code, null).andExpect(status().isCreated());

        assertThat(errorCode(create(code, null).andExpect(status().isConflict()))).isEqualTo("ORG_UNIT.CODE_TAKEN");
        UUID other = TestIdentities.organization(jdbc, "OB");
        sendJson(admin(other), post("/api/v1/org-units"), body("organizationId", other.toString(),
                "code", code, "kind", "AREA", "name", "Same code, other company")).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("an archived parent is refused; a parent of another company reads as absent to a super admin and as forbidden to an admin")
    void unusableParents() throws Exception {
        UUID archived = TestIdentities.orgUnit(jdbc, organization, "ARCH", null);
        jdbc.update("UPDATE organization.org_unit SET status = 'ARCHIVED' WHERE id = ?", archived);
        UUID other = TestIdentities.organization(jdbc, "OC");
        UUID foreign = TestIdentities.orgUnit(jdbc, other, "FOR", null);

        assertThat(errorCode(create(UniqueCode.of("A1"), archived).andExpect(status().isConflict())))
                .isEqualTo("ORG_UNIT.INACTIVE");
        assertThat(errorCode(sendJson(superAdmin(), post("/api/v1/org-units"), body(
                "organizationId", organization.toString(), "code", UniqueCode.of("A2"), "kind", "AREA", "name", "x",
                "parentOrgUnitId", foreign.toString())).andExpect(status().isNotFound())))
                .isEqualTo("ORG_UNIT.NOT_FOUND");
        create(UniqueCode.of("A3"), foreign).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("nesting stops at 12 levels")
    void depthLimit() throws Exception {
        UUID parent = null;
        for (int level = 1; level <= 12; level++) {
            parent = TestIdentities.orgUnit(jdbc, organization, "D", parent);
        }

        assertThat(errorCode(create(UniqueCode.of("DEEP"), parent).andExpect(status().isConflict())))
                .isEqualTo("ORG_UNIT.TOO_DEEP");
    }

    @Test
    @DisplayName("renames with a matching If-Match; a missing one is 428 and a stale one 412")
    void updatesWithVersion() throws Exception {
        UUID unit = idOf(create(UniqueCode.of("UPD"), null).andExpect(status().isCreated()));

        sendJson(admin, put("/api/v1/org-units/" + unit), body("kind", "AREA", "name", "x"))
                .andExpect(status().isPreconditionRequired());
        update(admin, unit, "Renamed", null).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Renamed"));
        sendJson(admin, put("/api/v1/org-units/" + unit), "\"0\"", body("kind", "AREA", "name", "Stale"))
                .andExpect(status().isPreconditionFailed());
        assertThat(auditCount("ORG_UNIT.UPDATED", unit)).isEqualTo(1);
        assertThat(auditCount("ORG_UNIT.MOVED", unit)).isZero();
    }

    @Test
    @DisplayName("moving under another org unit is audited; into itself or its own sub-unit is refused and nothing is written")
    void movesAndRefusesLoops() throws Exception {
        UUID top = TestIdentities.orgUnit(jdbc, organization, "T", null);
        UUID child = TestIdentities.orgUnit(jdbc, organization, "C", top);
        UUID grandchild = TestIdentities.orgUnit(jdbc, organization, "G", child);
        UUID elsewhere = TestIdentities.orgUnit(jdbc, organization, "E", null);

        for (UUID bad : new UUID[]{top, child, grandchild}) {
            assertThat(errorCode(update(admin, top, "T", bad).andExpect(status().isConflict())))
                    .isEqualTo("ORG_UNIT.PARENT_LOOP");
        }
        assertThat(jdbc.queryForObject("SELECT parent_org_unit_id FROM organization.org_unit WHERE id = ?",
                UUID.class, top)).isNull();

        update(admin, child, "C", elsewhere).andExpect(status().isOk())
                .andExpect(jsonPath("$.parentOrgUnitId").value(elsewhere.toString()));
        assertThat(auditCount("ORG_UNIT.MOVED", child)).isEqualTo(1);
    }

    @Test
    @DisplayName("an org unit with active sub-units, or one that still operates active locations, cannot be archived")
    void archiveGuards() throws Exception {
        UUID parent = TestIdentities.orgUnit(jdbc, organization, "P", null);
        UUID child = TestIdentities.orgUnit(jdbc, organization, "C", parent);
        UUID store = TestIdentities.location(jdbc, organization, "S", null, child, "STORE");

        assertThat(errorCode(send(admin, post("/api/v1/org-units/" + parent + "/archive")).andExpect(status().isConflict())))
                .isEqualTo("ORG_UNIT.HAS_ACTIVE_CHILDREN");
        assertThat(errorCode(send(admin, post("/api/v1/org-units/" + child + "/archive")).andExpect(status().isConflict())))
                .isEqualTo("ORG_UNIT.OPERATES_ACTIVE_LOCATIONS");

        jdbc.update("UPDATE organization.location SET status = 'ARCHIVED' WHERE id = ?", store);
        send(admin, post("/api/v1/org-units/" + child + "/archive")).andExpect(status().isOk());
        send(admin, post("/api/v1/org-units/" + parent + "/archive")).andExpect(status().isOk());
        assertThat(auditCount("ORG_UNIT.ARCHIVED", parent)).isEqualTo(1);

        assertThat(errorCode(send(admin, post("/api/v1/org-units/" + child + "/activate")).andExpect(status().isConflict())))
                .isEqualTo("ORG_UNIT.INACTIVE");
        send(admin, post("/api/v1/org-units/" + parent + "/activate")).andExpect(status().isOk());
        send(admin, post("/api/v1/org-units/" + child + "/activate")).andExpect(status().isOk());
        assertThat(auditCount("ORG_UNIT.ACTIVATED", child)).isEqualTo(1);
    }

    @Test
    @DisplayName("an area manager sees their area, what is beneath it and the region above it (never a sibling), may rename their own area, but cannot move it out from under the region")
    void containerAuthority() throws Exception {
        UUID region = TestIdentities.orgUnit(jdbc, organization, "REG", null);
        UUID area = TestIdentities.orgUnit(jdbc, organization, "ARE", region);
        UUID team = TestIdentities.orgUnit(jdbc, organization, "TEA", area);
        UUID sibling = TestIdentities.orgUnit(jdbc, organization, "SIB", region);
        String areaManager = staff(organization, "ORG_UNIT", area,
                OrganizationPermission.ORG_UNIT_READ, OrganizationPermission.ORG_UNIT_MANAGE);

        var list = send(areaManager, get("/api/v1/organizations/" + organization + "/org-units")).andExpect(status().isOk());
        // The region is visible because it is on the chain above the area (plan 29) - read-only; the sibling is not.
        assertThat(read(list).findValuesAsString("id")).containsExactlyInAnyOrder(region.toString(), area.toString(), team.toString());
        send(areaManager, get("/api/v1/org-units/" + sibling)).andExpect(status().isNotFound());

        update(areaManager, area, "Renamed area", region).andExpect(status().isOk());
        update(areaManager, area, "Renamed area", null).andExpect(status().isForbidden());
        update(areaManager, area, "Renamed area", sibling).andExpect(status().isForbidden()); // the destination is not theirs
        send(areaManager, post("/api/v1/org-units/" + area + "/archive")).andExpect(status().isForbidden());
        sendJson(areaManager, post("/api/v1/org-units"), body("organizationId", organization.toString(),
                "code", UniqueCode.of("NT"), "kind", "TEAM", "name", "New team", "parentOrgUnitId", area.toString()))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("a retried create with the same Idempotency-Key makes one org unit")
    void idempotent() throws Exception {
        String key = UUID.randomUUID().toString();
        String code = UniqueCode.of("IDEM");
        var request = body("organizationId", organization.toString(), "code", code, "kind", "AREA", "name", "Idem");

        UUID first = idOf(sendJson(admin, post("/api/v1/org-units").header("Idempotency-Key", key), request)
                .andExpect(status().isCreated()));
        UUID second = idOf(sendJson(admin, post("/api/v1/org-units").header("Idempotency-Key", key), request)
                .andExpect(status().isCreated()));

        assertThat(second).isEqualTo(first);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM organization.org_unit WHERE code = ?", Integer.class, code))
                .isEqualTo(1);
    }
}
