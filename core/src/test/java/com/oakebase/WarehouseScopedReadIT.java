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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Core plan 19f.3: warehouse staff work inside their own warehouse. A counter cashier holding
 * {@code SALES.READ} + {@code SALES.SELL} at one warehouse, and a storekeeper holding
 * {@code PURCHASING.READ} + {@code PURCHASING.RECEIVE} there, can do their whole job — sell, deliver,
 * receive against a purchase order, and read what they did — without organization-wide read. What
 * belongs to another warehouse stays invisible (404, the same answer as an id that does not exist —
 * rule 16), and financial documents (invoices) stay with organization-scoped staff.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("warehouse-scoped reads")
class WarehouseScopedReadIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    private String admin;
    private String cashier;
    private String storekeeper;
    private UUID org;
    private UUID branch;
    private UUID main;
    private UUID cold;
    private UUID uom;
    private UUID product;
    private UUID customer;
    private UUID supplier;
    private final Instant at = Instant.now().minus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);

    @BeforeEach
    void seed() throws Exception {
        admin = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        org = UUID.fromString(send(admin, post("/api/v1/organizations"), 201,
                "{\"code\":\"%s\",\"name\":\"Scoped Co\"}".formatted(UniqueCode.of("WSR"))).get("id").stringValue());
        branch = insert("INSERT INTO organization.branch (organization_id, code, name) VALUES (?, 'HQ', 'HQ')", org);
        main = insert("INSERT INTO organization.warehouse (organization_id, code, name) VALUES (?, 'MAIN', 'Main')", org);
        cold = insert("INSERT INTO organization.warehouse (organization_id, code, name) VALUES (?, 'COLD', 'Cold Room')", org);
        uom = insert("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre')", UniqueCode.of("L"));
        product = insert("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, 'MILK', 'Milk', ?)", org, uom);
        for (UUID warehouse : List.of(main, cold)) {
            jdbc.update("INSERT INTO inventory.stock_balance (warehouse_id, product_id, quantity_on_hand, avg_unit_cost) VALUES (?, ?, 100, 50)",
                    warehouse, product);
        }
        customer = insert("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, 'SHOP', 'Corner Shop')", org);
        supplier = insert("INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, 'FARM', 'Green Farm')", org);

        cashier = staff("cashier", "SALES.READ", "SALES.SELL");
        storekeeper = staff("store", "PURCHASING.READ", "PURCHASING.RECEIVE");
    }

    /** A user whose only grant is a role at the MAIN warehouse. */
    private String staff(String prefix, String... permissions) {
        UUID account = TestIdentities.account(jdbc, prefix, org);
        UUID role = TestIdentities.role(jdbc, "WH", "Warehouse " + prefix, org, permissions);
        TestIdentities.assign(jdbc, account, role, "WAREHOUSE", main);
        return "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    @Test
    @DisplayName("a cashier sells, delivers and reads at their warehouse; the other warehouse is a 404")
    void cashier() throws Exception {
        JsonNode mine = quickSale(cashier, main, 201);
        JsonNode theirs = quickSale(admin, cold, 201);

        // The staged path too: order, confirm, deliver — delivery used to demand organization READ.
        JsonNode order = send(cashier, post("/api/v1/sales-orders"), 201, """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":3,"unitPrice":80}]}"""
                .formatted(org, branch, main, customer, at, product, uom));
        String orderId = order.get("id").stringValue();
        send(cashier, post("/api/v1/sales-orders/" + orderId + "/confirm"), 200, "");
        send(cashier, post("/api/v1/deliveries"), 201, """
                {"salesOrderId":"%s","occurredAt":"%s","lines":[{"salesOrderLineId":"%s","quantity":3}]}"""
                .formatted(orderId, at, order.get("lines").get(0).get("id").stringValue()));

        assertThat(status(cashier, "/api/v1/sales-orders/" + id(mine, "order"))).isEqualTo(200);
        assertThat(status(cashier, "/api/v1/deliveries/" + id(mine, "delivery"))).isEqualTo(200);
        String hidden = body(cashier, "/api/v1/sales-orders/" + id(theirs, "order"));
        String missing = body(cashier, "/api/v1/sales-orders/" + UUID.randomUUID());
        assertThat(json.readTree(hidden).get("code").stringValue()).isEqualTo("SALES.SALES_ORDER_NOT_FOUND")
                .isEqualTo(json.readTree(missing).get("code").stringValue());
        assertThat(status(cashier, "/api/v1/deliveries/" + id(theirs, "delivery"))).isEqualTo(404);

        // Lists: their own warehouse when they name it; nothing for the other or for the organization.
        assertThat(walk(cashier, "/api/v1/sales-orders", "warehouseId", main.toString()))
                .containsExactlyInAnyOrder(orderId, id(mine, "order"));
        assertThat(walk(cashier, "/api/v1/deliveries", "warehouseId", main.toString())).hasSize(2);
        assertThat(walk(cashier, "/api/v1/sales-orders", "warehouseId", cold.toString())).isEmpty();
        assertThat(walk(cashier, "/api/v1/sales-orders")).isEmpty();
        // The organization-wide reader still sees both warehouses, and can narrow to one.
        assertThat(walk(admin, "/api/v1/sales-orders")).hasSize(3);
        assertThat(walk(admin, "/api/v1/sales-orders", "warehouseId", cold.toString()))
                .containsExactly(id(theirs, "order"));

        // Money documents are the office's: an invoice is not a warehouse document.
        assertThat(status(cashier, "/api/v1/sales-invoices/" + id(mine, "invoice"))).isEqualTo(404);
        // And selling from the other warehouse is refused.
        quickSale(cashier, cold, 403);
    }

    @Test
    @DisplayName("a storekeeper opens a purchase order, receives against it, and reads only their warehouse's receipts")
    void storekeeper() throws Exception {
        JsonNode po = send(admin, post("/api/v1/purchase-orders"), 201, """
                {"organizationId":"%s","branchId":"%s","supplierId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":10,"unitCost":50}]}"""
                .formatted(org, branch, supplier, at, product, uom));
        String poId = po.get("id").stringValue();
        send(admin, post("/api/v1/purchase-orders/" + poId + "/approve"), 200, "");

        // A purchase order names no warehouse: READ at any warehouse of its organization opens it.
        assertThat(status(storekeeper, "/api/v1/purchase-orders/" + poId)).isEqualTo(200);
        assertThat(walk(storekeeper, "/api/v1/purchase-orders")).containsExactly(poId);

        JsonNode grn = send(storekeeper, post("/api/v1/goods-receipts"), 201, """
                {"purchaseOrderId":"%s","warehouseId":"%s","occurredAt":"%s",
                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":4,"unitCost":50}]}"""
                .formatted(poId, main, at, po.get("lines").get(0).get("id").stringValue(), uom));
        JsonNode coldGrn = send(admin, post("/api/v1/goods-receipts"), 201, """
                {"purchaseOrderId":"%s","warehouseId":"%s","occurredAt":"%s",
                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":6,"unitCost":50}]}"""
                .formatted(poId, cold, at, po.get("lines").get(0).get("id").stringValue(), uom));

        assertThat(status(storekeeper, "/api/v1/goods-receipts/" + grn.get("id").stringValue())).isEqualTo(200);
        assertThat(status(storekeeper, "/api/v1/goods-receipts/" + coldGrn.get("id").stringValue())).isEqualTo(404);
        assertThat(walk(storekeeper, "/api/v1/goods-receipts", "warehouseId", main.toString()))
                .containsExactly(grn.get("id").stringValue());
        assertThat(walk(storekeeper, "/api/v1/goods-receipts")).isEmpty();

        JsonNode coldPurchase = send(admin, post("/api/v1/direct-purchases"), 201, """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","supplierId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":2,"unitCost":25}]}"""
                .formatted(org, branch, cold, supplier, at, product, uom));
        assertThat(status(storekeeper, "/api/v1/direct-purchases/" + coldPurchase.get("id").stringValue())).isEqualTo(404);
        assertThat(walk(storekeeper, "/api/v1/direct-purchases", "warehouseId", cold.toString())).isEmpty();
    }

    @Test
    @DisplayName("a warehouse grant opens nothing in another organization")
    void otherOrganization() throws Exception {
        UUID otherOrg = UUID.fromString(send(admin, post("/api/v1/organizations"), 201,
                "{\"code\":\"%s\",\"name\":\"Other Co\"}".formatted(UniqueCode.of("OTH"))).get("id").stringValue());
        UUID otherBranch = insert("INSERT INTO organization.branch (organization_id, code, name) VALUES (?, 'HQ', 'HQ')", otherOrg);
        UUID otherProduct = insert("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, 'MILK', 'Milk', ?)", otherOrg, uom);
        UUID otherSupplier = insert("INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, 'FARM', 'Farm')", otherOrg);
        JsonNode po = send(admin, post("/api/v1/purchase-orders"), 201, """
                {"organizationId":"%s","branchId":"%s","supplierId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":10,"unitCost":50}]}"""
                .formatted(otherOrg, otherBranch, otherSupplier, at, otherProduct, uom));
        String poId = po.get("id").stringValue();
        send(admin, post("/api/v1/purchase-orders/" + poId + "/approve"), 200, "");

        assertThat(status(storekeeper, "/api/v1/purchase-orders/" + poId)).isEqualTo(404);
        assertThat(walk(storekeeper, "/api/v1/purchase-orders", "organizationId", otherOrg.toString())).isEmpty();
        // Receiving into their own warehouse against a foreign order: the order does not exist for them.
        MvcResult receive = perform(storekeeper, post("/api/v1/goods-receipts"), """
                {"purchaseOrderId":"%s","warehouseId":"%s","occurredAt":"%s",
                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":1,"unitCost":50}]}"""
                .formatted(poId, main, at, po.get("lines").get(0).get("id").stringValue(), uom));
        assertThat(receive.getResponse().getStatus()).isEqualTo(404);
        assertThat(json.readTree(receive.getResponse().getContentAsString()).get("code").stringValue())
                .isEqualTo("PURCHASING.PURCHASE_ORDER_NOT_FOUND");
    }

    // ---------------------------------------------------------------- helpers

    private JsonNode quickSale(String bearer, UUID warehouse, int expected) throws Exception {
        return send(bearer, post("/api/v1/sales-orders/quick-sale"), expected, """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":2,"unitPrice":75}]}"""
                .formatted(org, branch, warehouse, customer, at, product, uom));
    }

    private static String id(JsonNode quickSale, String document) {
        return quickSale.get(document).get("id").stringValue();
    }

    private UUID insert(String sql, Object... args) {
        return jdbc.queryForObject(sql + " RETURNING id", UUID.class, args);
    }

    private MvcResult perform(String bearer, MockHttpServletRequestBuilder request, String body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", UUID.randomUUID().toString());
        if (!body.isEmpty()) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request).andReturn();
    }

    private JsonNode send(String bearer, MockHttpServletRequestBuilder request, int expected, String body) throws Exception {
        MvcResult result = perform(bearer, request, body);
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(expected);
        String content = result.getResponse().getContentAsString();
        return content.isEmpty() ? json.createObjectNode() : json.readTree(content);
    }

    private int status(String bearer, String path) throws Exception {
        return mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer)).andReturn().getResponse().getStatus();
    }

    private String body(String bearer, String path) throws Exception {
        return mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer)).andReturn().getResponse().getContentAsString();
    }

    /** Every id across every page at {@code limit=2}; {@code organizationId} defaults to this test's. */
    private List<String> walk(String bearer, String path, String... filters) throws Exception {
        List<String> ids = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            MockHttpServletRequestBuilder request = get(path).header(HttpHeaders.AUTHORIZATION, bearer).param("limit", "2");
            if (!List.of(filters).contains("organizationId")) {
                request.param("organizationId", org.toString());
            }
            for (int i = 0; i < filters.length; i += 2) {
                request.param(filters[i], filters[i + 1]);
            }
            if (cursor != null) {
                request.param("cursor", cursor);
            }
            MvcResult result = mvc.perform(request).andReturn();
            assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
            JsonNode page = json.readTree(result.getResponse().getContentAsString());
            page.get("items").forEach(item -> ids.add(item.get("id").stringValue()));
            cursor = page.get("nextCursor").isNull() ? null : page.get("nextCursor").stringValue();
            assertThat(++pages).isLessThan(10);
        } while (cursor != null);
        return ids;
    }
}
