package com.oakebase.organization;

import com.oakebase.organization.internal.permission.OrganizationPermission;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The location type endpoints (core plan 25): the business's own words for kinds of location. System types
 * are seeded, shared by every company and read-only; a company adds its own - a furniture shop adds
 * SHOWROOM without a developer.
 */
@DisplayName("location type API")
class LocationTypeApiIT extends AbstractLocationHttpIT {

    private UUID organization;
    private String admin;

    @BeforeEach
    void setUp() {
        organization = TestIdentities.organization(jdbc, "TA");
        admin = admin(organization);
    }

    private ResultActions create(String caller, UUID org, String code, List<String> capabilities) throws Exception {
        return sendJson(caller, post("/api/v1/location-types"), body("organizationId", org.toString(),
                "code", code, "name", "Type " + code, "capabilities", capabilities));
    }

    private String errorCode(ResultActions result) throws Exception {
        return read(result).get("code").asString();
    }

    @Test
    @DisplayName("the list holds the system types and the company's own, and none of another company's")
    void list() throws Exception {
        UUID mine = idOf(create(admin, organization, "SHOWROOM", List.of("SELL", "HOLD_STOCK"))
                .andExpect(status().isCreated()));
        UUID other = TestIdentities.organization(jdbc, "TB");
        create(admin(other), other, "THEIRS", List.of()).andExpect(status().isCreated());

        var result = send(admin, get("/api/v1/organizations/" + organization + "/location-types")).andExpect(status().isOk());
        List<String> codes = read(result).findValuesAsString("code");

        assertThat(codes).contains("STORE", "WAREHOUSE", "OFFICE", "SHOWROOM").doesNotContain("THEIRS");
        assertThat(codes).isSorted();
        assertThat(read(result).findValuesAsString("id")).contains(mine.toString());
    }

    @Test
    @DisplayName("a company creates its own type with default capabilities; an office-like type may have none")
    void createsCompanyType() throws Exception {
        var created = create(admin, organization, "SHOWROOM", List.of("SELL", "HOLD_STOCK"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.organizationId").value(organization.toString()))
                .andExpect(jsonPath("$.capabilities.length()").value(2));
        assertThat(etagOf(created)).isEqualTo("\"0\"");
        create(admin, organization, "DESK", List.of()).andExpect(status().isCreated())
                .andExpect(jsonPath("$.capabilities.length()").value(0));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM platform.audit_log WHERE action = 'LOCATION_TYPE.CREATED' AND entity_id = ?",
                Integer.class, idOf(created))).isEqualTo(1);
    }

    @Test
    @DisplayName("a company's code may not repeat a system code or its own, but another company may use the same code")
    void codeRules() throws Exception {
        assertThat(errorCode(create(admin, organization, "STORE", List.of()).andExpect(status().isConflict())))
                .isEqualTo("LOCATION_TYPE.CODE_TAKEN");
        create(admin, organization, "SHOWROOM", List.of()).andExpect(status().isCreated());
        assertThat(errorCode(create(admin, organization, "SHOWROOM", List.of()).andExpect(status().isConflict())))
                .isEqualTo("LOCATION_TYPE.CODE_TAKEN");

        UUID other = TestIdentities.organization(jdbc, "TC");
        create(admin(other), other, "SHOWROOM", List.of()).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("a system type can be read but never changed, retyped or archived")
    void systemTypesAreReadOnly() throws Exception {
        UUID store = systemType("STORE");

        send(admin, get("/api/v1/location-types/" + store)).andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("STORE")).andExpect(jsonPath("$.organizationId").doesNotExist());
        assertThat(errorCode(sendJson(admin, put("/api/v1/location-types/" + store), etag("location_type", store),
                body("name", "Shop", "capabilities", List.of())).andExpect(status().isConflict())))
                .isEqualTo("LOCATION_TYPE.IS_SYSTEM");
        assertThat(errorCode(send(admin, post("/api/v1/location-types/" + store + "/archive")).andExpect(status().isConflict())))
                .isEqualTo("LOCATION_TYPE.IS_SYSTEM");
    }

    @Test
    @DisplayName("editing a type's defaults never changes locations already created from it")
    void editingATypeDoesNotChangeExistingLocations() throws Exception {
        UUID type = idOf(create(admin, organization, "SHOWROOM", List.of("SELL", "HOLD_STOCK"))
                .andExpect(status().isCreated()));
        UUID location = idOf(sendJson(admin, post("/api/v1/locations"), body("organizationId", organization.toString(),
                "code", UniqueCode.of("SR"), "name", "Showroom 1", "locationTypeId", type.toString()))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.capabilities.length()").value(2)));

        sendJson(admin, put("/api/v1/location-types/" + type), etag("location_type", type),
                body("name", "Show room", "capabilities", List.of("SELL", "HOLD_STOCK", "RECEIVE")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.capabilities.length()").value(3));

        send(admin, get("/api/v1/locations/" + location)).andExpect(jsonPath("$.capabilities.length()").value(2));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM platform.audit_log WHERE action = 'LOCATION_TYPE.UPDATED' AND entity_id = ?",
                Integer.class, type)).isEqualTo(1);
    }

    @Test
    @DisplayName("an archived type can no longer be given to a new location, and can come back")
    void archiveAndActivate() throws Exception {
        UUID type = idOf(create(admin, organization, "TEMP", List.of("HOLD_STOCK")).andExpect(status().isCreated()));
        send(admin, post("/api/v1/location-types/" + type + "/archive")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"));

        sendJson(admin, post("/api/v1/locations"), body("organizationId", organization.toString(),
                "code", UniqueCode.of("X"), "name", "x", "locationTypeId", type.toString()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("LOCATION_TYPE.NOT_FOUND"));
        send(admin, post("/api/v1/location-types/" + type + "/activate")).andExpect(status().isOk());
        sendJson(admin, post("/api/v1/locations"), body("organizationId", organization.toString(),
                "code", UniqueCode.of("Y"), "name", "y", "locationTypeId", type.toString()))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("another company can neither read nor change this company's type; the answer is the same as for an unknown id")
    void isolation() throws Exception {
        UUID mine = idOf(create(admin, organization, "SHOWROOM", List.of()).andExpect(status().isCreated()));
        UUID other = TestIdentities.organization(jdbc, "TD");
        String foreignAdmin = admin(other);

        String hidden = send(foreignAdmin, get("/api/v1/location-types/" + mine)).andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        String absent = send(foreignAdmin, get("/api/v1/location-types/" + UUID.randomUUID())).andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(hidden).get("code").asString()).isEqualTo(json.readTree(absent).get("code").asString());
        sendJson(foreignAdmin, put("/api/v1/location-types/" + mine), etag("location_type", mine),
                body("name", "Hijacked", "capabilities", List.of())).andExpect(status().isNotFound());
        send(foreignAdmin, post("/api/v1/location-types/" + mine + "/archive")).andExpect(status().isNotFound());
        assertThat(read(send(foreignAdmin, get("/api/v1/organizations/" + organization + "/location-types"))))
                .as("a stranger to the company sees an empty list").isEmpty();
    }

    @Test
    @DisplayName("a reader may list and read types but not create or change them")
    void managingNeedsItsOwnPermission() throws Exception {
        String reader = staff(organization, "ORGANIZATION", organization, OrganizationPermission.LOCATION_READ);
        UUID mine = idOf(create(admin, organization, "SHOWROOM", List.of()).andExpect(status().isCreated()));

        send(reader, get("/api/v1/organizations/" + organization + "/location-types")).andExpect(status().isOk());
        send(reader, get("/api/v1/location-types/" + mine)).andExpect(status().isOk());
        create(reader, organization, "NOPE", List.of()).andExpect(status().isForbidden());
        sendJson(reader, put("/api/v1/location-types/" + mine), etag("location_type", mine),
                body("name", "x", "capabilities", List.of())).andExpect(status().isForbidden());
        send(reader, post("/api/v1/location-types/" + mine + "/archive")).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("a retried create with the same Idempotency-Key makes one type")
    void idempotent() throws Exception {
        String key = UUID.randomUUID().toString();
        var request = body("organizationId", organization.toString(), "code", "IDEMTYPE", "name", "Idem",
                "capabilities", List.of("SELL"));

        UUID first = idOf(sendJson(admin, post("/api/v1/location-types").header("Idempotency-Key", key), request)
                .andExpect(status().isCreated()));
        UUID second = idOf(sendJson(admin, post("/api/v1/location-types").header("Idempotency-Key", key), request)
                .andExpect(status().isCreated()));

        assertThat(second).isEqualTo(first);
    }
}
