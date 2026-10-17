package com.oakebase.platform;

import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.StatementCount;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * F-010 (core plan 34): a line's quantity is in the product's base unit while its {@code uomCode} is the unit it was
 * entered in - "2 cartons" once read "24 CTN". Every line view and the stock lists now also carry the base unit, so a
 * screen can label the quantity from the row alone.
 *
 * <p>One product held in pieces (PCS) and bought and sold by the carton (CTN, 12 pieces), taken through every
 * document that shows a unit.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("base unit on quantities")
class BaseUnitOnLinesIT extends AbstractIntegrationTest {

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
    private UUID store;
    private UUID warehouse;
    private UUID pieces;
    private UUID carton;
    private UUID product;
    private UUID supplier;
    private UUID customer;
    private String pieceCode;
    private String cartonCode;
    private final Instant when = Instant.now().minus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);

    @BeforeEach
    void seed() throws Exception {
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        org = id(send(post("/api/v1/organizations"), """
                {"code":"%s","name":"Unit Co"}""".formatted(UniqueCode.of("UNT"))), "id");
        store = TestIdentities.locationOf(jdbc, "STORE", org, "HQ", "HQ", null, false);
        warehouse = TestIdentities.locationOf(jdbc, "WAREHOUSE", org, "MAIN", "Main", null, false);
        pieceCode = UniqueCode.of("PCS");
        cartonCode = UniqueCode.of("CTN");
        pieces = insert("INSERT INTO catalog.uom (code, name) VALUES (?, 'Piece')", pieceCode);
        carton = insert("INSERT INTO catalog.uom (code, name) VALUES (?, 'Carton')", cartonCode);
        product = insert("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Juice', ?)",
                org, UniqueCode.of("JUICE"), pieces);
        jdbc.update("INSERT INTO catalog.uom_conversion (product_id, from_uom_id, to_uom_id, factor) VALUES (?, ?, ?, 12)",
                product, carton, pieces);
        supplier = insert("INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, 'SUP', 'Juice Co')", org);
        customer = insert("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, 'CUS', 'Corner Shop')", org);
        jdbc.update("INSERT INTO inventory.stock_balance (location_id, product_id, quantity_on_hand, avg_unit_cost) VALUES (?, ?, 1000, 5)",
                store, product);
    }

    @Test
    @DisplayName("purchase order, goods receipt and direct purchase lines: quantity in pieces, entered in cartons, base unit named")
    void purchasingLines() throws Exception {
        JsonNode order = send(post("/api/v1/purchase-orders").header("Idempotency-Key", key()), """
                {"organizationId":"%s","supplierId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":2,"unitCost":60.0000}]}"""
                .formatted(org, supplier, when, product, carton));
        assertLine(order.get("lines").get(0), "orderedQuantity", "24.000000");

        assertThat(mvc.perform(post("/api/v1/purchase-orders/" + order.get("id").stringValue() + "/approve")
                .header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", key()))
                .andReturn().getResponse().getStatus()).isEqualTo(200);
        JsonNode receipt = send(post("/api/v1/goods-receipts").header("Idempotency-Key", key()), """
                {"purchaseOrderId":"%s","locationId":"%s","occurredAt":"%s",
                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":2,"unitCost":60.0000}]}"""
                .formatted(order.get("id").stringValue(), warehouse, when,
                        order.get("lines").get(0).get("id").stringValue(), carton));
        assertLine(receipt.get("lines").get(0), "quantity", "24.000000");

        JsonNode direct = send(post("/api/v1/direct-purchases").header("Idempotency-Key", key()), """
                {"organizationId":"%s","locationId":"%s","supplierId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":3,"unitCost":60.0000}]}"""
                .formatted(org, warehouse, supplier, when, product, carton));
        assertLine(direct.get("lines").get(0), "quantity", "36.000000");

        // the same rows read back through the lists
        assertLine(read("/api/v1/purchase-orders", "organizationId", org.toString()).get("items").get(0).get("lines").get(0),
                "orderedQuantity", "24.000000");
    }

    @Test
    @DisplayName("sales order and delivery lines carry the base unit too")
    void salesLines() throws Exception {
        JsonNode sale = send(post("/api/v1/sales-orders/quick-sale").header("Idempotency-Key", key()), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":2,"unitPrice":90.0000}]}"""
                .formatted(org, store, customer, when, product, carton));

        assertLine(sale.get("order").get("lines").get(0), "orderedQuantity", "24.000000");
        assertLine(sale.get("delivery").get("lines").get(0), "quantity", "24.000000");
    }

    @Test
    @DisplayName("a product with no other unit repeats its own; stock balance and movement rows name the base unit")
    void stockRowsNameTheBaseUnit() throws Exception {
        send(post("/api/v1/sales-orders/quick-sale").header("Idempotency-Key", key()), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":5,"unitPrice":9.0000}]}"""
                .formatted(org, store, customer, when, product, pieces));

        JsonNode balance = read("/api/v1/inventory/balances", "locationId", store.toString()).get("items").get(0);
        assertThat(balance.get("baseUomId").stringValue()).isEqualTo(pieces.toString());
        assertThat(balance.get("baseUomCode").stringValue()).isEqualTo(pieceCode);

        JsonNode movement = read("/api/v1/inventory/movements", "locationId", store.toString()).get("items").get(0);
        assertThat(movement.get("baseUomId").stringValue()).isEqualTo(pieces.toString());
        assertThat(movement.get("baseUomCode").stringValue()).isEqualTo(pieceCode);
    }

    @Test
    @DisplayName("the unit lookups cost the same for a page of one line as for a page of many")
    void costDoesNotGrowWithThePage() throws Exception {
        sellOnePiece();
        long few = statements(() -> read("/api/v1/inventory/movements", "locationId", store.toString(), "limit", "1"));
        // Different products on the page: a lookup per product (instead of one for the page) would show here.
        for (int i = 0; i < 6; i++) {
            UUID another = insert("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Other', ?)",
                    org, UniqueCode.of("OTH"), pieces);
            jdbc.update("INSERT INTO inventory.stock_balance (location_id, product_id, quantity_on_hand, avg_unit_cost) VALUES (?, ?, 100, 5)",
                    store, another);
            sellOnePiece(another);
        }
        long many = statements(() -> read("/api/v1/inventory/movements", "locationId", store.toString(), "limit", "50"));
        assertThat(many).as("statements for 1 row vs 6 rows").isEqualTo(few);
    }

    // ---------------------------------------------------------------- helpers

    private void sellOnePiece() throws Exception {
        sellOnePiece(product);
    }

    private void sellOnePiece(UUID soldProduct) throws Exception {
        send(post("/api/v1/sales-orders/quick-sale").header("Idempotency-Key", key()), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitPrice":9.0000}]}"""
                .formatted(org, store, customer, when, soldProduct, pieces));
    }

    @Autowired
    private jakarta.persistence.EntityManagerFactory entityManagerFactory;

    /** Hibernate statements only - the stock lists read through JdbcTemplate, so this counts the catalog lookups. */
    private long statements(ThrowingRunnable call) {
        return StatementCount.of(entityManagerFactory, () -> {
            try {
                call.run();
                return null;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }).statements();
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private void assertLine(JsonNode line, String baseQuantityField, String baseQuantity) {
        assertThat(line.get(baseQuantityField).asDecimal()).as("quantity in the base unit")
                .isEqualByComparingTo(baseQuantity);
        assertThat(line.get("uomId").stringValue()).as("the unit it was entered in").isEqualTo(carton.toString());
        assertThat(line.get("uomCode").stringValue()).isEqualTo(cartonCode);
        assertThat(line.get("baseUomId").stringValue()).as("the unit the quantity is in").isEqualTo(pieces.toString());
        assertThat(line.get("baseUomCode").stringValue()).isEqualTo(pieceCode);
    }

    private JsonNode read(String path, String... params) throws Exception {
        MockHttpServletRequestBuilder request = get(path)
                .header(HttpHeaders.AUTHORIZATION, bearer);
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode send(MockHttpServletRequestBuilder request, String body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, bearer).contentType(MediaType.APPLICATION_JSON).content(body);
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
        return json.readTree(result.getResponse().getContentAsString());
    }

    private UUID insert(String sql, Object... args) {
        return jdbc.queryForObject(sql + " RETURNING id", UUID.class, args);
    }

    private static UUID id(JsonNode node, String field) {
        return UUID.fromString(node.get(field).stringValue());
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }
}
