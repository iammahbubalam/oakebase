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

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Core plan 18c: the master-data lists outside {@code catalog} share the {@code {items, nextCursor}}
 * envelope and walk every row exactly once, in their documented order, across pages. Each list is
 * seeded with raw SQL in a fresh organization — rows the code under test did not write, and no
 * other test's rows to shift the pages. Every walk uses {@code limit=2} over at least three rows,
 * so at least one cursor is issued and consumed.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("master-data list paging")
class MasterListPagingIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    private String bearer;
    private UUID organization;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void seed() {
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        // Raw SQL, not the API: no OrganizationCreated, so no default chart in the accounts walk.
        organization = TestIdentities.organization(jdbc, "PG");
    }

    private JsonNode page(String path, Map<String, String> params, String cursor) throws Exception {
        MockHttpServletRequestBuilder request = get(path).header(HttpHeaders.AUTHORIZATION, bearer)
                .param("limit", "2");
        params.forEach(request::param);
        if (cursor != null) {
            request.param("cursor", cursor);
        }
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        return json.readTree(result.getResponse().getContentAsString());
    }

    /** Every item's {@code field}, across every page, in the order served. */
    private List<String> walk(String path, Map<String, String> params, Function<JsonNode, String> field)
            throws Exception {
        List<String> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            JsonNode page = page(path, params, cursor);
            assertThat(page.get("items").size()).isLessThanOrEqualTo(2);
            page.get("items").forEach(item -> seen.add(field.apply(item)));
            cursor = page.get("nextCursor").isNull() ? null : page.get("nextCursor").stringValue();
            assertThat(++pages).as("pager must terminate").isLessThan(20);
        } while (cursor != null);
        return seen;
    }

    private static Function<JsonNode, String> text(String field) {
        return item -> item.get(field).stringValue();
    }

    private UUID customer(String code, String stage) {
        return jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name, stage) VALUES (?, ?, ?, ?) RETURNING id
                """, UUID.class, organization, code, code, stage);
    }

    @Test
    @DisplayName("customers page by code; the stage filter pages within itself")
    void customers() throws Exception {
        customer("C-E", "LEAD");
        customer("C-A", "CUSTOMER");
        customer("C-C", "LEAD");
        customer("C-B", "LEAD");
        customer("C-D", "CUSTOMER");

        Map<String, String> all = Map.of("organizationId", organization.toString());
        assertThat(walk("/api/v1/customers", all, text("code"))).containsExactly("C-A", "C-B", "C-C", "C-D", "C-E");
        Map<String, String> leads = Map.of("organizationId", organization.toString(), "stage", "LEAD");
        assertThat(walk("/api/v1/customers", leads, text("code"))).containsExactly("C-B", "C-C", "C-E");
    }

    @Test
    @DisplayName("a customer's interactions page newest first, ties broken by id")
    void customerInteractions() throws Exception {
        UUID customer = customer("C-INT", "CUSTOMER");
        Instant base = Instant.parse("2026-09-01T10:00:00Z");
        // Two share a timestamp and fall either side of the first page boundary (positions 2 and 3),
        // so the second page is only right if the id tie-break is.
        String[][] rows = {{"first", "0"}, {"tie-a", "7200"}, {"second", "3600"}, {"tie-b", "7200"}, {"latest", "10800"}};
        for (String[] row : rows) {
            jdbc.update("""
                    INSERT INTO customer.customer_interaction (customer_id, interaction_type, occurred_at, notes)
                    VALUES (?, 'CALL', ?, ?)
                    """, customer, Timestamp.from(base.plusSeconds(Long.parseLong(row[1]))), row[0]);
        }

        List<String> notes = walk("/api/v1/customers/" + customer + "/interactions", Map.of(), text("notes"));
        assertThat(notes).hasSize(5).doesNotHaveDuplicates();
        assertThat(notes.get(0)).isEqualTo("latest");
        assertThat(notes.subList(1, 3)).containsExactlyInAnyOrder("tie-a", "tie-b");
        assertThat(notes.subList(3, 5)).containsExactly("second", "first");
    }

    @Test
    @DisplayName("suppliers page by code")
    void suppliers() throws Exception {
        for (String code : List.of("S-C", "S-A", "S-B")) {
            jdbc.update("INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, ?)",
                    organization, code, code);
        }
        assertThat(walk("/api/v1/suppliers", Map.of("organizationId", organization.toString()), text("code")))
                .containsExactly("S-A", "S-B", "S-C");
    }

    @Test
    @DisplayName("batches page soonest expiry first, no expiry last; inactive only on opt-in")
    void batches() throws Exception {
        UUID uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id",
                UUID.class, unique("L"));
        UUID product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, 'MILK', 'Milk', ?)
                RETURNING id
                """, UUID.class, organization, uom);
        Object[][] rows = {
                {"B-NONE", null, "ACTIVE"}, {"B-LATE", "2026-12-01", "ACTIVE"}, {"B-SOON", "2026-10-01", "ACTIVE"},
                {"B-MID", "2026-11-01", "ACTIVE"}, {"B-GONE", "2026-09-01", "EXPIRED"}};
        for (Object[] row : rows) {
            jdbc.update("""
                    INSERT INTO inventory.batch (product_id, batch_no, expires_on, status) VALUES (?, ?, ?::date, ?)
                    """, product, row[0], row[1], row[2]);
        }

        assertThat(walk("/api/v1/inventory/batches", Map.of("productId", product.toString()), text("batchNo")))
                .containsExactly("B-SOON", "B-MID", "B-LATE", "B-NONE");
        assertThat(walk("/api/v1/inventory/batches", Map.of("productId", product.toString(), "includeInactive", "true"),
                text("batchNo"))).containsExactly("B-GONE", "B-SOON", "B-MID", "B-LATE", "B-NONE");
    }

    @Test
    @DisplayName("accounts page by code; the status filter pages within itself")
    void accounts() throws Exception {
        Object[][] rows = {{"4000", "ACTIVE"}, {"1000", "ACTIVE"}, {"3000", "ARCHIVED"}, {"2000", "ACTIVE"}};
        for (Object[] row : rows) {
            jdbc.update("""
                    INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, status)
                    VALUES (?, ?, ?, 'ASSET', 'DEBIT', ?)
                    """, organization, row[0], "Account " + row[0], row[1]);
        }
        assertThat(walk("/api/v1/accounts", Map.of("organizationId", organization.toString()), text("code")))
                .containsExactly("1000", "2000", "3000", "4000");
        assertThat(walk("/api/v1/accounts", Map.of("organizationId", organization.toString(), "status", "ACTIVE"),
                text("code"))).containsExactly("1000", "2000", "4000");
    }

    @Test
    @DisplayName("roles page by code, with their permissions, archived ones left out")
    void roles() throws Exception {
        for (String code : List.of("R-C", "R-A", "R-B")) {
            UUID role = TestIdentities.role(jdbc, code, "Role " + code, organization);
            jdbc.update("UPDATE identity.role SET code = ? WHERE id = ?", code, role);
            jdbc.update("INSERT INTO identity.role_permission (role_id, permission_code) VALUES (?, 'CATALOG.PRODUCT_READ')",
                    role);
        }
        UUID archived = TestIdentities.role(jdbc, "R-0", "Archived", organization);
        jdbc.update("UPDATE identity.role SET code = 'R-0', status = 'ARCHIVED' WHERE id = ?", archived);

        Map<String, String> params = Map.of("organizationId", organization.toString());
        assertThat(walk("/api/v1/roles", params, text("code"))).containsExactly("R-A", "R-B", "R-C");
        assertThat(page("/api/v1/roles", params, null).get("items").get(0).get("permissions").toString())
                .contains("CATALOG.PRODUCT_READ");
    }

    @Test
    @DisplayName("users page by username, this organization's only")
    void users() throws Exception {
        String prefix = unique("pg");
        for (String suffix : List.of("c", "a", "b")) {
            jdbc.update("""
                    INSERT INTO identity.account (organization_id, username, password_hash, display_name)
                    VALUES (?, ?, 'not-a-real-hash', ?)
                    """, organization, prefix + suffix, suffix);
        }
        assertThat(walk("/api/v1/users", Map.of("organizationId", organization.toString()), text("username")))
                .containsExactly(prefix + "a", prefix + "b", prefix + "c");
    }

    @Test
    @DisplayName("a customer's recurring templates page newest first, archived ones included")
    void recurringOrderTemplates() throws Exception {
        UUID customer = customer("C-REC", "CUSTOMER");
        UUID branch = jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name) VALUES (?, 'HQ', 'HQ') RETURNING id
                """, UUID.class, organization);
        UUID warehouse = jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name) VALUES (?, 'WH', 'Main') RETURNING id
                """, UUID.class, organization);
        Object[][] rows = {{"oldest", "2026-01-01T00:00:00Z", "ARCHIVED"}, {"newest", "2026-04-01T00:00:00Z", "ACTIVE"},
                {"middle", "2026-02-01T00:00:00Z", "ARCHIVED"}};
        for (Object[] row : rows) {
            jdbc.update("""
                    INSERT INTO sales.recurring_order_template
                        (organization_id, branch_id, warehouse_id, customer_id, starts_on, memo, status, created_at)
                    VALUES (?, ?, ?, ?, DATE '2026-01-01', ?, ?, ?)
                    """, organization, branch, warehouse, customer, row[0], row[2],
                    Timestamp.from(Instant.parse((String) row[1])));
        }
        assertThat(walk("/api/v1/recurring-order-templates",
                Map.of("organizationId", organization.toString(), "customerId", customer.toString()), text("memo")))
                .containsExactly("newest", "middle", "oldest");
    }

    @Test
    @DisplayName("a cursor whose key does not parse is 400 COMMON.INVALID_CURSOR, not a 500")
    void unparseableKeyIsRefused() throws Exception {
        // A "batches" cursor, correctly tagged, carrying a date that is not a date.
        String cursor = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString(("batches\u001fnot-a-date\u001f" + UUID.randomUUID()).getBytes());
        UUID uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id",
                UUID.class, unique("L"));
        UUID product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, 'P1', 'P1', ?)
                RETURNING id
                """, UUID.class, organization, uom);

        MvcResult result = mvc.perform(get("/api/v1/inventory/batches").header(HttpHeaders.AUTHORIZATION, bearer)
                .param("productId", product.toString()).param("cursor", cursor)).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(json.readTree(result.getResponse().getContentAsString()).get("code").stringValue())
                .isEqualTo("COMMON.INVALID_CURSOR");
    }
}
