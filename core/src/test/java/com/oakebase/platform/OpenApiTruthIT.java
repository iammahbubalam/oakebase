package com.oakebase.platform;

import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * The spec's claims about presence and null, checked against what the server really sends (core
 * plan 18, E5) — the audit the web app ran by hand, made permanent.
 *
 * <p>Rows are seeded with every optional field left empty (raw SQL for master data; one quick sale
 * over HTTP, unpaid and without a memo, for the documents), then each read endpoint is called once
 * and its JSON walked against the operation's documented schema:
 * <ul>
 *   <li>a {@code null} value must be allowed by the schema ({@code type} includes {@code "null"},
 *       or {@code anyOf} offers it);</li>
 *   <li>every property the schema lists as {@code required} must be present;</li>
 *   <li>every property the server sends must be documented.</li>
 * </ul>
 * A field that can be null but lacks {@code @Nullable} fails here the first time a response carries
 * the null — which is why the seed leaves every optional field empty.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("OpenAPI truth — responses match the spec")
class OpenApiTruthIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    private JsonNode spec;
    private String bearer;
    private final List<String> violations = new ArrayList<>();

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @Test
    @DisplayName("every null the server sends is documented as nullable, every required field is present")
    void responsesMatchTheSpec() throws Exception {
        spec = json.readTree(mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString());
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));

        // ---- a company created over HTTP: default chart and fiscal year, then one bare quick sale
        UUID org = uuid(call("post /api/v1/organizations", post("/api/v1/organizations"), """
                {"code":"%s","name":"Truth Co"}""".formatted(unique("TRU"))), "id");
        UUID location = TestIdentities.locationOf(jdbc, "STORE", org, unique("BR"), "HQ", null, false);
        UUID stockLocation = TestIdentities.locationOf(jdbc, "WAREHOUSE", org, unique("WH"), "Main", null, false);
        UUID orgUnit = TestIdentities.orgUnit(jdbc, org, "OU", null);
        UUID locationType = jdbc.queryForObject(
                "SELECT id FROM organization.location_type WHERE code = 'STORE' AND organization_id IS NULL", UUID.class);
        UUID uom = insert("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre')", unique("L"));
        UUID product = insert("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Milk', ?)",
                org, unique("MILK"), uom);
        jdbc.update("INSERT INTO inventory.stock_balance (location_id, product_id, quantity_on_hand, avg_unit_cost) VALUES (?, ?, 100, 50)",
                stockLocation, product);
        jdbc.update("INSERT INTO inventory.stock_balance (location_id, product_id, quantity_on_hand, avg_unit_cost) VALUES (?, ?, 100, 50)",
                location, product);
        UUID customer = insert("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Walk-in')",
                org, unique("CUST"));
        UUID supplier = insert("INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, 'Farm')",
                org, unique("SUP"));
        UUID category = insert("INSERT INTO catalog.category (organization_id, code, name) VALUES (?, ?, 'Dairy')",
                org, unique("CAT"));
        UUID taxCode = insert("INSERT INTO catalog.tax_code (code, name, rate) VALUES (?, 'Zero', 0)", unique("TX"));
        UUID batch = insert("INSERT INTO inventory.batch (product_id, batch_no) VALUES (?, ?)", product, unique("B"));
        UUID user = TestIdentities.account(jdbc, "truth", org);
        UUID account = jdbc.queryForObject("SELECT id FROM accounting.account WHERE organization_id = ? AND role = 'CASH'",
                UUID.class, org);
        UUID fiscalYear = jdbc.queryForObject("SELECT id FROM accounting.fiscal_year WHERE organization_id = ?",
                UUID.class, org);

        JsonNode sale = call("post /api/v1/sales-orders/quick-sale", post("/api/v1/sales-orders/quick-sale")
                .header("Idempotency-Key", UUID.randomUUID().toString()), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":2,"unitPrice":75.0000}]}"""
                .formatted(org, location, customer, Instant.now().minusSeconds(60), product, uom));
        JsonNode purchase = call("post /api/v1/direct-purchases", post("/api/v1/direct-purchases")
                .header("Idempotency-Key", UUID.randomUUID().toString()), """
                {"organizationId":"%s","locationId":"%s","supplierId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":3,"unitCost":40.0000}]}"""
                .formatted(org, stockLocation, supplier, Instant.now().minusSeconds(30), product, uom));
        call("post /api/v1/supplier-payments", post("/api/v1/supplier-payments")
                .header("Idempotency-Key", UUID.randomUUID().toString()), """
                {"organizationId":"%s","supplierId":"%s","amount":50.0000,"paymentMethod":"CASH",
                 "occurredAt":"%s","paidDocumentType":"DIRECT_PURCHASE","paidDocumentId":"%s"}"""
                .formatted(org, supplier, Instant.now().minusSeconds(20), purchase.get("id").stringValue()));
        UUID order = uuid(sale.get("order"), "id");
        UUID delivery = uuid(sale.get("delivery"), "id");
        UUID invoice = uuid(sale.get("invoice"), "id");

        // ---- plan 19b: an unpriced draft (lineTotal null), a stock location-scoped assignment, a daily
        //      template (due today, nothing prepared yet: orderId null), a customer price
        UUID draft = insert("""
                INSERT INTO sales.sales_order (organization_id, location_id, customer_id, order_no, occurred_at)
                VALUES (?, ?, ?, ?, now())""", org, location, customer, unique("SO-D"));
        jdbc.update("""
                INSERT INTO sales.sales_order_line (sales_order_id, line_no, product_id, uom_id, ordered_quantity, entered_quantity)
                VALUES (?, 1, ?, ?, 1, 1)""", draft, product, uom);
        TestIdentities.assign(jdbc, user, TestIdentities.role(jdbc, "STK", "Storekeeper", org, "INVENTORY.READ"),
                "LOCATION", stockLocation);
        JsonNode template = call("post /api/v1/recurring-order-templates", post("/api/v1/recurring-order-templates"), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","startsOn":"%s",
                 "slots":[{"kind":"DAILY","productId":"%s","uomId":"%s","quantity":1}]}"""
                .formatted(org, location, customer, java.time.LocalDate.now(java.time.ZoneId.of("Asia/Dhaka")),
                        product, uom));
        call("post /api/v1/customer-prices", post("/api/v1/customer-prices")
                .header("Idempotency-Key", UUID.randomUUID().toString()), """
                {"organizationId":"%s","customerId":"%s","productId":"%s","uomId":"%s","unitPrice":72.5000}"""
                .formatted(org, customer, product, uom));

        // ---- plan 25c: a stock transfer (a request, so nothing moves), and a location's inventory settings
        JsonNode transfer = call("post /api/v1/stock-transfers", post("/api/v1/stock-transfers")
                .header("Idempotency-Key", UUID.randomUUID().toString()), """
                {"mode":"REQUEST","fromLocationId":"%s","toLocationId":"%s",
                 "lines":[{"productId":"%s","quantity":5}]}"""
                .formatted(stockLocation, location, product));
        call("put /api/v1/inventory/locations/{locationId}/settings",
                put("/api/v1/inventory/locations/" + location + "/settings").header("If-Match", "\"0\""),
                "{\"allowNegativeStock\":true}");

        // ---- every read, once
        Map<String, String> reads = new LinkedHashMap<>();
        reads.put("/api/v1/me", "/api/v1/me");
        reads.put("/api/v1/me/sessions", "/api/v1/me/sessions");
        reads.put("/api/v1/organizations", "/api/v1/organizations");
        reads.put("/api/v1/organizations/{id}", "/api/v1/organizations/" + org);
        reads.put("/api/v1/organizations/{organizationId}/locations", "/api/v1/organizations/" + org + "/locations");
        reads.put("/api/v1/locations/{id}", "/api/v1/locations/" + location);
        reads.put("/api/v1/organizations/{organizationId}/org-units", "/api/v1/organizations/" + org + "/org-units");
        reads.put("/api/v1/org-units/{id}", "/api/v1/org-units/" + orgUnit);
        reads.put("/api/v1/organizations/{organizationId}/location-types", "/api/v1/organizations/" + org + "/location-types");
        reads.put("/api/v1/location-types/{id}", "/api/v1/location-types/" + locationType);
        reads.put("/api/v1/inventory/locations", "/api/v1/inventory/locations?organizationId=" + org);
        reads.put("/api/v1/inventory/locations/{locationId}/settings", "/api/v1/inventory/locations/" + location + "/settings");
        reads.put("/api/v1/inventory/availability", "/api/v1/inventory/availability?organizationId=" + org + "&productId=" + product);
        reads.put("/api/v1/stock-transfers", "/api/v1/stock-transfers?organizationId=" + org);
        reads.put("/api/v1/stock-transfers/{id}", "/api/v1/stock-transfers/" + transfer.get("id").stringValue());
        reads.put("/api/v1/products", "/api/v1/products?organizationId=" + org);
        reads.put("/api/v1/products/{id}", "/api/v1/products/" + product);
        reads.put("/api/v1/categories", "/api/v1/categories?organizationId=" + org);
        reads.put("/api/v1/categories/{id}", "/api/v1/categories/" + category);
        reads.put("/api/v1/uoms/{id}", "/api/v1/uoms/" + uom);
        reads.put("/api/v1/tax-codes/{id}", "/api/v1/tax-codes/" + taxCode);
        reads.put("/api/v1/customers", "/api/v1/customers?organizationId=" + org);
        reads.put("/api/v1/customers/{id}", "/api/v1/customers/" + customer);
        reads.put("/api/v1/suppliers", "/api/v1/suppliers?organizationId=" + org);
        reads.put("/api/v1/suppliers/{id}", "/api/v1/suppliers/" + supplier);
        reads.put("/api/v1/inventory/batches", "/api/v1/inventory/batches?productId=" + product);
        reads.put("/api/v1/inventory/batches/{id}", "/api/v1/inventory/batches/" + batch);
        reads.put("/api/v1/inventory/balances", "/api/v1/inventory/balances?locationId=" + stockLocation + "&productId=" + product);
        reads.put("/api/v1/inventory/movements", "/api/v1/inventory/movements?locationId=" + stockLocation);
        reads.put("/api/v1/inventory/reservations", "/api/v1/inventory/reservations?locationId=" + stockLocation);
        reads.put("/api/v1/accounts", "/api/v1/accounts?organizationId=" + org);
        reads.put("/api/v1/accounts/{id}", "/api/v1/accounts/" + account);
        reads.put("/api/v1/ledger/accounts/{accountId}/balance", "/api/v1/ledger/accounts/" + account + "/balance");
        reads.put("/api/v1/fiscal-years", "/api/v1/fiscal-years?organizationId=" + org);
        reads.put("/api/v1/fiscal-years/{id}", "/api/v1/fiscal-years/" + fiscalYear);
        reads.put("/api/v1/ledger/trial-balance", "/api/v1/ledger/trial-balance?organizationId=" + org + "&fiscalYearId=" + fiscalYear);
        reads.put("/api/v1/users", "/api/v1/users?organizationId=" + org);
        reads.put("/api/v1/users/{id}", "/api/v1/users/" + user + "?organizationId=" + org);
        reads.put("/api/v1/roles", "/api/v1/roles?organizationId=" + org);
        reads.put("/api/v1/sales-orders", "/api/v1/sales-orders?organizationId=" + org);
        reads.put("/api/v1/sales-orders/{id}", "/api/v1/sales-orders/" + order);
        reads.put("/api/v1/deliveries/{id}", "/api/v1/deliveries/" + delivery);
        reads.put("/api/v1/sales-invoices/{id}", "/api/v1/sales-invoices/" + invoice);
        reads.put("/api/v1/deliveries", "/api/v1/deliveries?organizationId=" + org);
        reads.put("/api/v1/sales-invoices", "/api/v1/sales-invoices?organizationId=" + org);
        reads.put("/api/v1/customer-receipts", "/api/v1/customer-receipts?organizationId=" + org);
        reads.put("/api/v1/direct-purchases/{id}", "/api/v1/direct-purchases/" + purchase.get("id").stringValue());
        reads.put("/api/v1/direct-purchases", "/api/v1/direct-purchases?organizationId=" + org);
        reads.put("/api/v1/supplier-payments", "/api/v1/supplier-payments?organizationId=" + org);
        reads.put("/api/v1/goods-receipts", "/api/v1/goods-receipts?organizationId=" + org);
        reads.put("/api/v1/supplier-invoices", "/api/v1/supplier-invoices?organizationId=" + org);
        reads.put("/api/v1/journal-entries", "/api/v1/journal-entries?organizationId=" + org);
        reads.put("/api/v1/users/{accountId}/roles", "/api/v1/users/" + user + "/roles?organizationId=" + org);
        reads.put("/api/v1/recurring-order-templates/{id}", "/api/v1/recurring-order-templates/" + template.get("id").stringValue());
        reads.put("/api/v1/recurring-order-templates", "/api/v1/recurring-order-templates?organizationId=" + org + "&customerId=" + customer);
        reads.put("/api/v1/recurring-order-templates/due", "/api/v1/recurring-order-templates/due?organizationId=" + org
                + "&date=" + java.time.LocalDate.now(java.time.ZoneId.of("Asia/Dhaka")));
        reads.put("/api/v1/customer-prices", "/api/v1/customer-prices?organizationId=" + org + "&customerId=" + customer);
        reads.put("/api/v1/customers/{customerId}/statement",
                "/api/v1/customers/" + customer + "/statement?organizationId=" + org);
        reads.put("/api/v1/purchase-orders", "/api/v1/purchase-orders?organizationId=" + org);
        reads.put("/api/v1/audit-log", "/api/v1/audit-log");
        for (Map.Entry<String, String> read : reads.entrySet()) {
            call("get " + read.getKey(), get(read.getValue()), null);
        }
        // Same template as the priced order's read above, so not in the map: the unpriced draft.
        call("get /api/v1/sales-orders/{id}", get("/api/v1/sales-orders/" + draft), null);

        // ---- errors: a 404 and a 400 with field details
        callExpecting("get /api/v1/products/{id}", get("/api/v1/products/" + UUID.randomUUID()), null, "404");
        callExpecting("post /api/v1/categories", post("/api/v1/categories"), "{}", "400");

        assertThat(violations).isEmpty();
    }

    // ---------------------------------------------------------------- calling

    private JsonNode call(String operation, MockHttpServletRequestBuilder request, String body) throws Exception {
        return callExpecting(operation, request, body, null);
    }

    /** Sends the request, then walks the body against the documented schema for the status it got. */
    private JsonNode callExpecting(String operation, MockHttpServletRequestBuilder request, String body,
                                   String expectedStatus) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, bearer);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        MvcResult result = mvc.perform(request).andReturn();
        String status = String.valueOf(result.getResponse().getStatus());
        String content = result.getResponse().getContentAsString();
        if (expectedStatus != null) {
            assertThat(status).as(operation + ": " + content).isEqualTo(expectedStatus);
        } else {
            assertThat(status).as(operation + ": " + content).startsWith("2");
        }
        String[] parts = operation.split(" ", 2);
        JsonNode documented = spec.get("paths").get(parts[1]).get(parts[0]).get("responses").get(status);
        assertThat(documented).as(operation + " does not document status " + status).isNotNull();
        JsonNode node = json.readTree(content);
        walk(operation + " " + status, node, documented.at("/content/application~1json/schema"));
        return node;
    }

    // ---------------------------------------------------------------- walking

    private void walk(String where, JsonNode value, JsonNode schema) {
        schema = resolve(schema);
        if (value.isNull()) {
            if (!allowsNull(schema)) {
                violations.add(where + " is null but not documented as nullable");
            }
            return;
        }
        JsonNode anyOf = schema.get("anyOf");
        if (anyOf != null) {
            for (JsonNode option : anyOf) {
                if (!(option.has("type") && "null".equals(option.get("type").stringValue()))) {
                    walk(where, value, option);
                    return;
                }
            }
        }
        if (value.isArray() && schema.has("items")) {
            int i = 0;
            for (JsonNode item : value) {
                walk(where + "[" + i++ + "]", item, schema.get("items"));
            }
            return;
        }
        if (value.isObject() && schema.has("properties")) {
            JsonNode properties = schema.get("properties");
            Set<String> required = new HashSet<>();
            if (schema.has("required")) {
                schema.get("required").forEach(r -> required.add(r.stringValue()));
            }
            for (String name : required) {
                if (!value.has(name)) {
                    violations.add(where + "." + name + " is required but absent");
                }
            }
            for (String name : value.propertyNames()) {
                if (!properties.has(name)) {
                    violations.add(where + "." + name + " is sent but not documented");
                } else {
                    walk(where + "." + name, value.get(name), properties.get(name));
                }
            }
        }
    }

    private JsonNode resolve(JsonNode schema) {
        while (schema.has("$ref")) {
            String ref = schema.get("$ref").stringValue();
            schema = spec.get("components").get("schemas").get(ref.substring(ref.lastIndexOf('/') + 1));
        }
        return schema;
    }

    private static boolean allowsNull(JsonNode schema) {
        JsonNode type = schema.get("type");
        if (type != null && type.isArray()) {
            for (JsonNode t : type) {
                if ("null".equals(t.stringValue())) {
                    return true;
                }
            }
        }
        JsonNode anyOf = schema.get("anyOf");
        if (anyOf != null) {
            for (JsonNode option : anyOf) {
                if (option.has("type") && "null".equals(option.get("type").stringValue())) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- seeding

    private UUID insert(String sql, Object... args) {
        return jdbc.queryForObject(sql + " RETURNING id", UUID.class, args);
    }

    private static UUID uuid(JsonNode node, String field) {
        return UUID.fromString(node.get(field).stringValue());
    }
}
