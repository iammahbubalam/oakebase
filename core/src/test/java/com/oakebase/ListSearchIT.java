package com.oakebase;

import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Core plan 19c: {@code ?q=} on the product, customer and supplier lists — code starts with it, or
 * name contains it, case-insensitively; a {@code %} or {@code _} typed matches itself; the result
 * pages like the unfiltered list and combines with the list's other filters. Rows are seeded with
 * raw SQL in a fresh organization so nothing else shifts the results.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("list search (?q=)")
class ListSearchIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    private String bearer;
    private UUID org;

    @BeforeEach
    void seed() {
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        org = TestIdentities.organization(jdbc, "SRCH");
        UUID uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id",
                UUID.class, UniqueCode.of("L"));
        String[][] products = {
                {"MILK-1L", "Fresh Milk 1 Litre"}, {"MILK-500", "Fresh Milk 500ml"}, {"GHEE-1", "Pure Ghee"},
                {"BUT-1", "Butter made from MILK"}, {"CHS-1", "Cheddar"}, {"SALE-1", "Yogurt 50% off"},
                {"SALEX1", "Yogurt 50 off"}};
        for (String[] p : products) {
            jdbc.update("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, ?, ?)",
                    org, p[0], p[1], uom);
        }
        String[][] customers = {{"SHOP-1", "Corner Shop", "CUSTOMER"}, {"SHOP-2", "Milk Bar", "LEAD"},
                {"HOTEL-1", "Shopping Mall Hotel", "CUSTOMER"}};
        for (String[] c : customers) {
            jdbc.update("INSERT INTO customer.customer (organization_id, code, name, stage) VALUES (?, ?, ?, ?)",
                    org, c[0], c[1], c[2]);
        }
        for (String[] s : new String[][]{{"FARM-1", "Green Farm"}, {"DAIRY-1", "Farmers Dairy Coop"}, {"TRK-1", "Transport"}}) {
            jdbc.update("INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, ?)", org, s[0], s[1]);
        }
    }

    /** Every code the search returns, across every page at {@code limit=2}, in the order served. */
    private List<String> search(String path, String q, String... extra) throws Exception {
        List<String> codes = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            MockHttpServletRequestBuilder request = get(path).header(HttpHeaders.AUTHORIZATION, bearer)
                    .param("organizationId", org.toString()).param("limit", "2").param("q", q);
            for (int i = 0; i < extra.length; i += 2) {
                request.param(extra[i], extra[i + 1]);
            }
            if (cursor != null) {
                request.param("cursor", cursor);
            }
            MvcResult result = mvc.perform(request).andReturn();
            assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
            JsonNode page = json.readTree(result.getResponse().getContentAsString());
            page.get("items").forEach(item -> codes.add(item.get("code").stringValue()));
            cursor = page.get("nextCursor").isNull() ? null : page.get("nextCursor").stringValue();
            assertThat(++pages).isLessThan(10);
        } while (cursor != null);
        return codes;
    }

    @Test
    @DisplayName("code prefix or name contains, case-insensitive, paged in code order")
    void codePrefixOrNameContains() throws Exception {
        // "milk": MILK-1L and MILK-500 by code prefix, BUT-1 by name ("made from MILK").
        assertThat(search("/api/v1/products", "milk")).containsExactly("BUT-1", "MILK-1L", "MILK-500");
        assertThat(search("/api/v1/products", "  MiLk ")).containsExactly("BUT-1", "MILK-1L", "MILK-500");
        // A code match is a prefix only: "1L" is inside MILK-1L's code but starts no code, and is in no name.
        assertThat(search("/api/v1/products", "1L")).isEmpty();
        assertThat(search("/api/v1/products", "ghee")).containsExactly("GHEE-1");
    }

    @Test
    @DisplayName("a % or _ in the search matches itself, not as a wildcard")
    void wildcardsAreLiteral() throws Exception {
        assertThat(search("/api/v1/products", "50%")).containsExactly("SALE-1");
        // "SALE_" must not match SALEX1 by treating _ as "any one character".
        assertThat(search("/api/v1/products", "SALE_")).isEmpty();
        assertThat(search("/api/v1/products", "SALE-")).containsExactly("SALE-1");
    }

    @Test
    @DisplayName("customers: search combines with stage; suppliers search the same way")
    void customersAndSuppliers() throws Exception {
        assertThat(search("/api/v1/customers", "shop")).containsExactly("HOTEL-1", "SHOP-1", "SHOP-2");
        assertThat(search("/api/v1/customers", "shop", "stage", "CUSTOMER")).containsExactly("HOTEL-1", "SHOP-1");
        assertThat(search("/api/v1/suppliers", "farm")).containsExactly("DAIRY-1", "FARM-1");
    }

    @Test
    @DisplayName("users: q finds a username or display name by substring, case-insensitively, paged (shared board F-008)")
    void users() throws Exception {
        String[][] staff = {{"karim.store", "Karim Mia"}, {"nasrin.accounts", "Nasrin Akter"},
                {"rahim.manager", "Rahim Uddin"}, {"store.keeper2", "Second Keeper"}};
        for (String[] u : staff) {
            jdbc.update("INSERT INTO identity.account (organization_id, username, password_hash, display_name) VALUES (?, ?, 'x', ?)",
                    org, u[0], u[1]);
        }
        // "STORE": inside karim.store and store.keeper2 (username), not in any display name here.
        assertThat(usernames("STORE")).containsExactly("karim.store", "store.keeper2");
        // Display name, mid-word: "Akter" -> nasrin.accounts; a username fragment and a name fragment can differ.
        assertThat(usernames("kter")).containsExactly("nasrin.accounts");
        assertThat(usernames("rahim")).containsExactly("rahim.manager");
        // A literal % matches nothing, not everything; blank is no filter.
        assertThat(usernames("%")).isEmpty();
        assertThat(usernames(" ")).hasSize(4);
        // Another organization's staff never match.
        UUID other = TestIdentities.organization(jdbc, "OTHU");
        jdbc.update("INSERT INTO identity.account (organization_id, username, password_hash, display_name) VALUES (?, 'store.other', 'x', 'Other')", other);
        assertThat(usernames("store")).doesNotContain("store.other");
    }

    private List<String> usernames(String q) throws Exception {
        List<String> found = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            MockHttpServletRequestBuilder request = get("/api/v1/users").header(HttpHeaders.AUTHORIZATION, bearer)
                    .param("organizationId", org.toString()).param("limit", "2").param("q", q);
            if (cursor != null) {
                request.param("cursor", cursor);
            }
            MvcResult result = mvc.perform(request).andReturn();
            assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
            JsonNode page = json.readTree(result.getResponse().getContentAsString());
            page.get("items").forEach(item -> found.add(item.get("username").stringValue()));
            cursor = page.get("nextCursor").isNull() ? null : page.get("nextCursor").stringValue();
            assertThat(++pages).isLessThan(10);
        } while (cursor != null);
        return found;
    }

    @Test
    @DisplayName("a blank q is no filter; one longer than 100 characters is 400 COMMON.VALIDATION_FAILED")
    void blankAndTooLong() throws Exception {
        assertThat(search("/api/v1/suppliers", " ")).containsExactly("DAIRY-1", "FARM-1", "TRK-1");

        MvcResult tooLong = mvc.perform(get("/api/v1/products").header(HttpHeaders.AUTHORIZATION, bearer)
                .param("organizationId", org.toString()).param("q", "x".repeat(101))).andReturn();
        assertThat(tooLong.getResponse().getStatus()).isEqualTo(400);
        assertThat(json.readTree(tooLong.getResponse().getContentAsString()).get("code").stringValue())
                .isEqualTo("COMMON.VALIDATION_FAILED");
    }
}
