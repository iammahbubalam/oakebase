package com.oakebase.supplier;

import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.supplier.internal.permission.SupplierPermission;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * <strong>Test 6 of the nine mandatory tests, fifth module.</strong> A user scoped to organization
 * A cannot read or mutate organization B's supplier by supplying its id directly. Same shape as
 * {@code CatalogIsolationIT}/{@code LocationIsolationIT}.
 *
 * <p>Supplier has no scope narrower than organization — see plan 06's "Permissions" — so there is
 * only one boundary to prove: organization A's user against organization B's data.
 */
@DisplayName("supplier isolation")
@AutoConfigureMockMvc
class SupplierIsolationIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TokenIssuer tokens;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID organizationA;
    private UUID organizationB;
    private UUID supplierA;
    private UUID supplierB;
    private UUID addressB;

    /** Holds {@code SUPPLIER.READ}/{@code SUPPLIER.MANAGE} within organization A only. */
    private String adminOfA;

    /** Holds {@code SUPPLIER.READ} only within organization A — cannot manage anything. */
    private String readerOfA;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void setUp() {
        organizationA = TestIdentities.organization(jdbc, "OA");
        organizationB = TestIdentities.organization(jdbc, "OB");

        supplierA = jdbc.queryForObject("""
                INSERT INTO supplier.supplier (organization_id, code, name)
                VALUES (?, ?, 'Supplier A') RETURNING id
                """, UUID.class, organizationA, unique("SA"));

        supplierB = jdbc.queryForObject("""
                INSERT INTO supplier.supplier (organization_id, code, name)
                VALUES (?, ?, 'Supplier B') RETURNING id
                """, UUID.class, organizationB, unique("SB"));

        addressB = jdbc.queryForObject("""
                INSERT INTO supplier.supplier_address (supplier_id, address_type, address_city)
                VALUES (?, 'REGISTERED', 'City B') RETURNING id
                """, UUID.class, supplierB);

        jdbc.update("""
                INSERT INTO supplier.supplier_contact (supplier_id, name) VALUES (?, 'Contact B')
                """, supplierB);

        UUID account = TestIdentities.account(jdbc, "admin", organizationA);
        UUID role = TestIdentities.role(jdbc, "SUA", "Supplier Admin", organizationA,
                SupplierPermission.READ.code(), SupplierPermission.MANAGE.code());
        TestIdentities.assign(jdbc, account, role, "ORGANIZATION", organizationA);
        adminOfA = "Bearer " + tokens.issue(PrincipalType.STAFF, account);

        UUID readerAccount = TestIdentities.account(jdbc, "reader", organizationA);
        UUID readerRole = TestIdentities.role(jdbc, "SUR", "Supplier Reader", organizationA,
                SupplierPermission.READ.code());
        TestIdentities.assign(jdbc, readerAccount, readerRole, "ORGANIZATION", organizationA);
        readerOfA = "Bearer " + tokens.issue(PrincipalType.STAFF, readerAccount);
    }

    private ResultActions perform(MockHttpServletRequestBuilder request, String bearer)
            throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer));
    }

    @Test
    @DisplayName("organization A's admin cannot read organization B's supplier by direct id")
    void cannotReadAcrossOrganizations() throws Exception {
        MvcResult result = perform(get("/api/v1/suppliers/" + supplierB), adminOfA).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(result.getResponse().getContentAsString()).contains("SUPPLIER.NOT_FOUND");
    }

    @Test
    @DisplayName("an out-of-scope read is audited, even though the response is a 404 — found "
            + "missing by the definition-of-done audit, 2026-09-08")
    void outOfScopeReadIsAudited() throws Exception {
        Integer before = jdbc.queryForObject("""
                SELECT count(*) FROM platform.audit_log WHERE action = 'SECURITY.PERMISSION_DENIED'
                """, Integer.class);

        perform(get("/api/v1/suppliers/" + supplierB), adminOfA).andReturn();

        Integer after = jdbc.queryForObject("""
                SELECT count(*) FROM platform.audit_log WHERE action = 'SECURITY.PERMISSION_DENIED'
                """, Integer.class);

        assertThat(after).as("the denial must leave a trace, even though the response is a 404")
                .isEqualTo(before + 1);
    }

    @Test
    @DisplayName("organization A's admin cannot archive organization B's supplier by direct id — "
            + "same 404, not 403, so the response cannot be used to probe existence")
    void cannotArchiveAcrossOrganizations() throws Exception {
        MvcResult result =
                perform(post("/api/v1/suppliers/" + supplierB + "/archive"), adminOfA).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(result.getResponse().getContentAsString()).contains("SUPPLIER.NOT_FOUND");
    }

    @Test
    @DisplayName("the list endpoint for organization B returns nothing to organization A's admin")
    void listIsScopedToOrganization() throws Exception {
        MvcResult result = perform(
                        get("/api/v1/suppliers").param("organizationId", organizationB.toString()),
                        adminOfA)
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsString()).isEqualTo("{\"items\":[],\"nextCursor\":null}");
    }

    @Test
    @DisplayName("a reader holding only SUPPLIER.READ cannot manage a supplier in their own organization")
    void readerCannotManage() throws Exception {
        MvcResult result = perform(post("/api/v1/suppliers/" + supplierA + "/archive"), readerOfA)
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    @DisplayName("organization A's admin cannot delete organization B's supplier's address by direct id")
    void cannotDeleteAddressAcrossOrganizations() throws Exception {
        MvcResult result = perform(
                        delete("/api/v1/suppliers/" + supplierB + "/addresses/" + addressB), adminOfA)
                .andReturn();

        // The parent supplier itself is not found, before the address id is ever considered.
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    @DisplayName("organization A's admin cannot reach organization B's supplier's contacts")
    void cannotListContactsAcrossOrganizations() throws Exception {
        MvcResult result =
                perform(get("/api/v1/suppliers/" + supplierB + "/contacts"), adminOfA).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    @DisplayName("organization A's admin cannot create an address on organization B's supplier")
    void cannotCreateAddressAcrossOrganizations() throws Exception {
        MvcResult result = perform(post("/api/v1/suppliers/" + supplierB + "/addresses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"addressType":"OTHER"}
                                """), adminOfA)
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(404);
    }

    /**
     * The gap every other test in this class cannot see: they all pair an out-of-scope
     * <em>parent</em> with a child id, which 404s one step earlier at {@code requireManageable} and
     * never reaches the child-ownership filter at all. This pairs the caller's own, in-scope
     * supplier with another organization's child id — the only case that actually exercises
     * {@code SupplierAddressService.require}'s {@code .filter(candidate -> candidate.getSupplierId()
     * .equals(supplierId))} line. Found untested by the definition-of-done audit, 2026-09-08 — the
     * production check already existed and already worked; nothing proved it.
     */
    @Test
    @DisplayName("a foreign address id under the caller's own supplier cannot be overwritten, and "
            + "is left untouched")
    void foreignAddressIdUnderOwnSupplierIsNotFound() throws Exception {
        MvcResult result = perform(put("/api/v1/suppliers/" + supplierA + "/addresses/" + addressB)
                        .header(HttpHeaders.IF_MATCH, "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"addressType":"OTHER","address":{"city":"HIJACKED"}}
                                """), adminOfA)
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(result.getResponse().getContentAsString()).contains("SUPPLIER.ADDRESS_NOT_FOUND");

        String stillOwnedBy = jdbc.queryForObject(
                "SELECT supplier_id FROM supplier.supplier_address WHERE id = ?",
                String.class, addressB);
        assertThat(stillOwnedBy).isEqualTo(supplierB.toString());
        String city = jdbc.queryForObject(
                "SELECT address_city FROM supplier.supplier_address WHERE id = ?",
                String.class, addressB);
        assertThat(city).isEqualTo("City B");
    }
}
