package com.oakebase.organization;

import com.jayway.jsonpath.JsonPath;
import com.oakebase.organization.internal.permission.OrganizationPermission;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code WarehouseService.listFor} had the identical defect {@code BranchIsolationIT} already
 * covers for branches: a blanket {@code authorization.require(WAREHOUSE_READ, organization scope)}
 * refused everyone except an org-wide holder, so a user granted {@code WAREHOUSE_READ} only at
 * their own warehouse — the ordinary case — got a flat 403 listing the one warehouse they actually
 * have. Fixed the same way: filter per row instead of requiring org-wide reach up front.
 *
 * <p>No test covered this endpoint at all before this file — not the bug, not its absence, not the
 * direct-read isolation the rest of this class checks alongside it.
 */
@DisplayName("warehouse isolation")
@AutoConfigureMockMvc
class WarehouseIsolationIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TokenIssuer tokens;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID organization;
    private UUID warehouseA;
    private UUID warehouseB;

    /** Holds WAREHOUSE_READ, but only at warehouse A. */
    private String staffAtA;

    @BeforeEach
    void setUp() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Test Org')
                RETURNING id
                """, UUID.class, UniqueCode.of("O"));

        warehouseA = warehouse("A");
        warehouseB = warehouse("B");

        UUID account = TestIdentities.account(jdbc, "staff");
        UUID role = TestIdentities.role(jdbc, "WH", "Warehouse Staff",
                OrganizationPermission.WAREHOUSE_READ.code());
        TestIdentities.assign(jdbc, account, role, "WAREHOUSE", warehouseA);

        staffAtA = "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    private UUID warehouse(String label) {
        return jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name)
                VALUES (?, ?, ?) RETURNING id
                """, UUID.class, organization, UniqueCode.of(label),
                "Warehouse " + label);
    }

    private ResultActions asStaff(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, staffAtA));
    }

    // ---------------------------------------------------------------- direct read, the control

    @Test
    @DisplayName("can read their own warehouse")
    void readsOwnWarehouse() throws Exception {
        asStaff(get("/api/v1/warehouses/" + warehouseA))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("reading another warehouse by direct id is 404, not 403")
    void cannotReadAnotherWarehouse() throws Exception {
        asStaff(get("/api/v1/warehouses/" + warehouseB))
                .andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- the fix

    @Test
    @DisplayName("listing the organization returns only the warehouse actually held, not a 403 or everything")
    void listShowsOnlyTheWarehouseHeld() throws Exception {
        String body = asStaff(get("/api/v1/organizations/" + organization + "/warehouses"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        List<String> ids = JsonPath.read(body, "$[*].id");
        assertThat(ids)
                .as("warehouse A, held, must be there; warehouse B, not held, must not")
                .containsExactly(warehouseA.toString());
    }

    @Test
    @DisplayName("an unauthenticated caller gets 401, not 404")
    void unauthenticatedIsUnauthorized() throws Exception {
        mvc.perform(get("/api/v1/warehouses/" + warehouseA))
                .andExpect(status().isUnauthorized());
    }
}
