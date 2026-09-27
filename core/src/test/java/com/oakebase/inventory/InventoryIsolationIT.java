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
 * Test 6: a caller scoped to warehouse A cannot reach warehouse B by direct id. Conventions as in
 * {@code organization.WarehouseIsolationIT}.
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
    private UUID warehouseA;
    private UUID warehouseB;
    private UUID product;

    /** Holds INVENTORY.READ and INVENTORY.ADJUST, but only at warehouse A. */
    private String staffAtA;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void setUp() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Iso Co') RETURNING id
                """, UUID.class, unique("IO"));

        warehouseA = warehouse();
        warehouseB = warehouse();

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
                InventoryPermission.TRANSFER.code());
        TestIdentities.assign(jdbc, account, role, "WAREHOUSE", warehouseA);

        // A balance to read in warehouse B, seeded directly — the point is that staffAtA cannot
        // see it, not that it takes an HTTP call to create it.
        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, quantity_on_hand)
                VALUES (?, ?, 100)
                """, warehouseB, product);

        staffAtA = "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    private UUID warehouse() {
        return jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name)
                VALUES (?, ?, 'Store') RETURNING id
                """, UUID.class, organization, unique("WH"));
    }

    private ResultActions asStaff(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, staffAtA));
    }

    @Test
    @DisplayName("can read balances at their own warehouse")
    void readsOwnWarehouseBalances() throws Exception {
        asStaff(get("/api/v1/inventory/balances")
                .param("warehouseId", warehouseA.toString())
                .param("productId", product.toString()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("reading balances at another warehouse by direct id is 404, not 403")
    void cannotReadAnotherWarehouseBalances() throws Exception {
        asStaff(get("/api/v1/inventory/balances")
                .param("warehouseId", warehouseB.toString())
                .param("productId", product.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("an out-of-scope warehouse and a nonexistent one return the identical error code, not just the same status")
    void outOfScopeAndNonexistentAreIndistinguishable() throws Exception {
        String outOfScope = asStaff(get("/api/v1/inventory/balances")
                        .param("warehouseId", warehouseB.toString())
                        .param("productId", product.toString()))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        String nonexistent = asStaff(get("/api/v1/inventory/balances")
                        .param("warehouseId", UUID.randomUUID().toString())
                        .param("productId", product.toString()))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<String>read(outOfScope, "$.code"))
                .as("a matching status with a differing code would still be an existence oracle")
                .isEqualTo(JsonPath.read(nonexistent, "$.code"));
    }

    @Test
    @DisplayName("reading the movement ledger at another warehouse is 404, not 403")
    void cannotReadAnotherWarehouseMovements() throws Exception {
        asStaff(get("/api/v1/inventory/movements")
                .param("warehouseId", warehouseB.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("adjusting stock at another warehouse by direct id is 404, not 403")
    void cannotAdjustAnotherWarehouse() throws Exception {
        asStaff(post("/api/v1/inventory/adjustments")
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .content("""
                        {"warehouseId":"%s","productId":"%s","quantity":10,"unitCost":1,
                         "reasonCode":"OPENING_BALANCE"}
                        """.formatted(warehouseB, product)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("transferring out of a warehouse not held is 404, not 403")
    void cannotTransferFromAnotherWarehouse() throws Exception {
        asStaff(post("/api/v1/inventory/transfers")
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .content("""
                        {"productId":"%s","quantity":1,
                         "fromWarehouseId":"%s","toWarehouseId":"%s"}
                        """.formatted(product, warehouseB, warehouseA)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("transferring into a warehouse not held is refused even though the source is held")
    void cannotTransferIntoAnotherWarehouse() throws Exception {
        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, quantity_on_hand)
                VALUES (?, ?, 100)
                """, warehouseA, product);

        asStaff(post("/api/v1/inventory/transfers")
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .content("""
                        {"productId":"%s","quantity":1,
                         "fromWarehouseId":"%s","toWarehouseId":"%s"}
                        """.formatted(product, warehouseA, warehouseB)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("an unauthenticated caller gets 401, not 404")
    void unauthenticatedIsUnauthorized() throws Exception {
        mvc.perform(get("/api/v1/inventory/balances")
                        .param("warehouseId", warehouseA.toString())
                        .param("productId", product.toString()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("reading reservations at another warehouse by direct id is 404, not an empty list")
    void cannotReadAnotherWarehouseReservations() throws Exception {
        jdbc.update("""
                UPDATE inventory.stock_balance SET quantity_reserved = 10
                WHERE warehouse_id = ? AND product_id = ?
                """, warehouseB, product);
        jdbc.update("""
                INSERT INTO inventory.stock_reservation
                    (warehouse_id, product_id, quantity, source_doc_type, source_doc_id,
                     source_doc_line_id, expires_at)
                VALUES (?, ?, 10, 'SALES_ORDER', ?, ?, now() + interval '1 day')
                """, warehouseB, product, UUID.randomUUID(), UUID.randomUUID());

        asStaff(get("/api/v1/inventory/reservations").param("warehouseId", warehouseB.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("reading reservations at their own warehouse succeeds")
    void readsOwnWarehouseReservations() throws Exception {
        asStaff(get("/api/v1/inventory/reservations").param("warehouseId", warehouseA.toString()))
                .andExpect(status().isOk());
    }
}
