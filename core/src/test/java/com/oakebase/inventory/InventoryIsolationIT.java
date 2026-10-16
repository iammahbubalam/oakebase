package com.oakebase.inventory;

import com.jayway.jsonpath.JsonPath;
import com.oakebase.inventory.internal.permission.InventoryPermission;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Test 6: a caller scoped to stock location A cannot reach stock location B by direct id. Conventions as in
 * {@code LocationApiIT} and {@code ContainerAuthorityIT}.
 */
@DisplayName("inventory isolation")
@AutoConfigureMockMvc
class InventoryIsolationIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TokenIssuer tokens;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID organization;
    private UUID stockLocationA;
    private UUID stockLocationB;
    private UUID product;

    /** Holds INVENTORY.READ and INVENTORY.ADJUST, but only at stock location A. */
    private String staffAtA;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void setUp() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Iso Co') RETURNING id
                """, UUID.class, unique("IO"));

        stockLocationA = stockLocation();
        stockLocationB = stockLocation();

        UUID uom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Kilogram') RETURNING id
                """, UUID.class, unique("KG"));
        product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, organization, unique("MILK"), uom);

        UUID account = TestIdentities.account(jdbc, "staff");
        UUID role = TestIdentities.role(jdbc, "INV", "Inventory Staff",
                InventoryPermission.READ.code(), InventoryPermission.ADJUST.code(),
                InventoryPermission.TRANSFER_DISPATCH.code(), InventoryPermission.TRANSFER_RECEIVE.code());
        TestIdentities.assign(jdbc, account, role, "LOCATION", stockLocationA);

        // A balance to read in stock location B, seeded directly — the point is that staffAtA cannot
        // see it, not that it takes an HTTP call to create it.
        jdbc.update("""
                INSERT INTO inventory.stock_balance (location_id, product_id, quantity_on_hand)
                VALUES (?, ?, 100)
                """, stockLocationB, product);

        staffAtA = "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    private UUID stockLocation() {
        return TestIdentities.locationOf(jdbc, "WAREHOUSE", organization, unique("WH"), "Store", null, false);
    }

    private ResultActions asStaff(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, staffAtA));
    }

    @Test
    @DisplayName("can read balances at their own stock location")
    void readsOwnStockLocationBalances() throws Exception {
        asStaff(get("/api/v1/inventory/balances")
                .param("locationId", stockLocationA.toString())
                .param("productId", product.toString()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("reading balances at another stock location by direct id is 404, not 403")
    void cannotReadAnotherStockLocationBalances() throws Exception {
        asStaff(get("/api/v1/inventory/balances")
                .param("locationId", stockLocationB.toString())
                .param("productId", product.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("an out-of-scope stock location and a nonexistent one return the identical error code, not just the same status")
    void outOfScopeAndNonexistentAreIndistinguishable() throws Exception {
        String outOfScope = asStaff(get("/api/v1/inventory/balances")
                        .param("locationId", stockLocationB.toString())
                        .param("productId", product.toString()))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        String nonexistent = asStaff(get("/api/v1/inventory/balances")
                        .param("locationId", UUID.randomUUID().toString())
                        .param("productId", product.toString()))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<String>read(outOfScope, "$.code"))
                .as("a matching status with a differing code would still be an existence oracle")
                .isEqualTo(JsonPath.read(nonexistent, "$.code"));
    }

    @Test
    @DisplayName("reading the movement ledger at another stock location is 404, not 403")
    void cannotReadAnotherStockLocationMovements() throws Exception {
        asStaff(get("/api/v1/inventory/movements")
                .param("locationId", stockLocationB.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("adjusting stock at another stock location by direct id is 404, not 403")
    void cannotAdjustAnotherStockLocation() throws Exception {
        asStaff(post("/api/v1/inventory/adjustments")
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .content("""
                        {"locationId":"%s","productId":"%s","quantity":10,"unitCost":1,
                         "reasonCode":"OPENING_BALANCE"}
                        """.formatted(stockLocationB, product)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("transferring out of a stock location not held is 404, not 403")
    void cannotTransferFromAnotherStockLocation() throws Exception {
        asStaff(post("/api/v1/inventory/transfers")
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .content("""
                        {"productId":"%s","quantity":1,
                         "fromLocationId":"%s","toLocationId":"%s"}
                        """.formatted(product, stockLocationB, stockLocationA)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("transferring into a stock location not held is refused even though the source is held")
    void cannotTransferIntoAnotherStockLocation() throws Exception {
        jdbc.update("""
                INSERT INTO inventory.stock_balance (location_id, product_id, quantity_on_hand)
                VALUES (?, ?, 100)
                """, stockLocationA, product);

        asStaff(post("/api/v1/inventory/transfers")
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .content("""
                        {"productId":"%s","quantity":1,
                         "fromLocationId":"%s","toLocationId":"%s"}
                        """.formatted(product, stockLocationA, stockLocationB)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("an unauthenticated caller gets 401, not 404")
    void unauthenticatedIsUnauthorized() throws Exception {
        mvc.perform(get("/api/v1/inventory/balances")
                        .param("locationId", stockLocationA.toString())
                        .param("productId", product.toString()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("reading reservations at another stock location by direct id is 404, not an empty list")
    void cannotReadAnotherStockLocationReservations() throws Exception {
        jdbc.update("""
                UPDATE inventory.stock_balance SET quantity_reserved = 10
                WHERE location_id = ? AND product_id = ?
                """, stockLocationB, product);
        jdbc.update("""
                INSERT INTO inventory.stock_reservation
                    (location_id, product_id, quantity, source_doc_type, source_doc_id,
                     source_doc_line_id, expires_at)
                VALUES (?, ?, 10, 'SALES_ORDER', ?, ?, now() + interval '1 day')
                """, stockLocationB, product, UUID.randomUUID(), UUID.randomUUID());

        asStaff(get("/api/v1/inventory/reservations").param("locationId", stockLocationB.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("reading reservations at their own stock location succeeds")
    void readsOwnStockLocationReservations() throws Exception {
        asStaff(get("/api/v1/inventory/reservations").param("locationId", stockLocationA.toString()))
                .andExpect(status().isOk());
    }
}
