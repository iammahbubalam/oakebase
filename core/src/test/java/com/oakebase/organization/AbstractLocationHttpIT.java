package com.oakebase.organization;

import com.oakebase.organization.internal.permission.OrganizationPermission;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * What the location, org unit and location type HTTP tests share: callers with exactly the grants a test
 * names, and small helpers to send JSON and read the answer. A caller built here holds <em>only</em> the
 * permissions given, at <em>only</em> the scope given, so a test proves what that scope reaches and nothing
 * more - a super admin would pass every check and prove nothing.
 */
@AutoConfigureMockMvc
abstract class AbstractLocationHttpIT extends AbstractIntegrationTest {

    protected static final OrganizationPermission[] EVERYTHING = {
            OrganizationPermission.LOCATION_READ, OrganizationPermission.LOCATION_MANAGE,
            OrganizationPermission.ORG_UNIT_READ, OrganizationPermission.ORG_UNIT_MANAGE,
            OrganizationPermission.LOCATION_TYPE_MANAGE};

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected TokenIssuer tokens;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected ObjectMapper json;

    /** A caller in {@code organization} holding the permissions at one scope ({@code ORGANIZATION}, {@code ORG_UNIT}, {@code LOCATION}). */
    protected String staff(UUID organization, String scopeType, UUID scopeId, OrganizationPermission... permissions) {
        UUID account = TestIdentities.account(jdbc, "loc", organization);
        String[] codes = new String[permissions.length];
        for (int i = 0; i < permissions.length; i++) {
            codes[i] = permissions[i].code();
        }
        UUID role = TestIdentities.role(jdbc, "LR", "Test role", organization, codes);
        TestIdentities.assign(jdbc, account, role, scopeType, scopeId);
        return "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    /** Everything about locations, org units and types, across the whole organization. */
    protected String admin(UUID organization) {
        return staff(organization, "ORGANIZATION", organization, EVERYTHING);
    }

    protected String superAdmin() {
        return "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
    }

    protected ResultActions send(String bearer, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer));
    }

    protected ResultActions sendJson(String bearer, MockHttpServletRequestBuilder request, Map<String, ?> body)
            throws Exception {
        return send(bearer, request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    protected ResultActions sendJson(String bearer, MockHttpServletRequestBuilder request, String ifMatch,
                                     Map<String, ?> body) throws Exception {
        return sendJson(bearer, request.header(HttpHeaders.IF_MATCH, ifMatch), body);
    }

    protected JsonNode read(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    protected UUID idOf(ResultActions result) throws Exception {
        return UUID.fromString(read(result).get("id").asString());
    }

    protected String etagOf(ResultActions result) {
        return result.andReturn().getResponse().getHeader(HttpHeaders.ETAG);
    }

    /** The current ETag of a location, org unit or type, straight from the database version column. */
    protected String etag(String table, UUID id) {
        Long version = jdbc.queryForObject("SELECT version FROM organization." + table + " WHERE id = ?",
                Long.class, id);
        return "\"" + version + "\"";
    }

    protected UUID systemType(String code) {
        return jdbc.queryForObject(
                "SELECT id FROM organization.location_type WHERE code = ? AND organization_id IS NULL",
                UUID.class, code);
    }

    /** Builds a JSON body from alternating keys and values; a null value is left out. */
    protected static Map<String, Object> body(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            if (keyValues[i + 1] != null) {
                map.put((String) keyValues[i], keyValues[i + 1]);
            }
        }
        return map;
    }

    /** The complete body of a location update that changes nothing but what the given pairs override. */
    protected Map<String, Object> updateBody(UUID location, Object... overrides) {
        Map<String, Object> current = jdbc.queryForMap("""
                SELECT name, parent_location_id, location_type_id, operated_by_org_unit_id
                FROM organization.location WHERE id = ?
                """, location);
        Map<String, Object> map = body(
                "name", current.get("name"),
                "parentLocationId", current.get("parent_location_id") == null ? null : current.get("parent_location_id").toString(),
                "locationTypeId", current.get("location_type_id").toString(),
                "operatedByOrgUnitId", current.get("operated_by_org_unit_id") == null ? null : current.get("operated_by_org_unit_id").toString(),
                "capabilities", jdbc.queryForList(
                        "SELECT capability FROM organization.location_capability WHERE location_id = ? ORDER BY 1",
                        String.class, location));
        for (int i = 0; i < overrides.length; i += 2) {
            if (overrides[i + 1] == null) {
                map.remove((String) overrides[i]);
            } else {
                map.put((String) overrides[i], overrides[i + 1]);
            }
        }
        return map;
    }
}
