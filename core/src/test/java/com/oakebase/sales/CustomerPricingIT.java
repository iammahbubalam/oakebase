package com.oakebase.sales;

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

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Plan 16's price book: a customer's own price, auto-filled when a line comes without one, always
 * overridable, with history — a new price never re-prices anything already recorded. Fixtures are
 * raw SQL.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("customer pricing")
class CustomerPricingIT extends AbstractIntegrationTest {

    private static final String PRICES = "/api/v1/customer-prices";
    private static final String SUGGEST = "/api/v1/sales-prices/suggest";
    private static final String SALES_ORDERS = "/api/v1/sales-orders";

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
    private UUID branch;
    private UUID warehouse;
    private UUID litre;
    private UUID milk;
    private UUID customer;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Dairy Co') RETURNING id
                """, UUID.class, unique("PR"));
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        branch = jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, 'HQ') RETURNING id
                """, UUID.class, organization, unique("BR"));
        warehouse = jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name) VALUES (?, ?, 'Main') RETURNING id
                """, UUID.class, organization, unique("WH"));
        litre = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id
                """, UUID.class, unique("L"));
        milk = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, organization, unique("MILK"), litre);
        customer = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Bulk Buyer')
                RETURNING id
                """, UUID.class, organization, unique("CUST"));
    }

    private MvcResult postJson(String path, String content) throws Exception {
        return mvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, bearer)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(content))
                .andReturn();
    }

    private MvcResult getWith(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer)).andReturn();
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private MvcResult setPrice(String unitPrice, String effectiveFrom) throws Exception {
        String from = effectiveFrom == null ? "" : ",\"effectiveFrom\":\"" + effectiveFrom + "\"";
        return postJson(PRICES, """
                {"organizationId":"%s","customerId":"%s","productId":"%s","uomId":"%s","unitPrice":%s%s}
                """.formatted(organization, customer, milk, litre, unitPrice, from));
    }

    private MvcResult orderAt(String occurredAt, String unitPriceField) throws Exception {
        return postJson(SALES_ORDERS, """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":10%s}]}
                """.formatted(organization, branch, warehouse, customer, occurredAt, milk, litre, unitPriceField));
    }

    private MvcResult suggest() throws Exception {
        return getWith(get(SUGGEST).param("organizationId", organization.toString())
                .param("customerId", customer.toString()).param("productId", milk.toString())
                .param("uomId", litre.toString()));
    }

    @Test
    @DisplayName("an order line with no price takes the customer's own price; a sent price wins")
    void autoFillAndOverride() throws Exception {
        assertThat(setPrice("85", "2026-09-01T00:00:00Z").getResponse().getStatus()).isEqualTo(201);

        JsonNode filled = body(orderAt("2026-09-22T09:00:00Z", ""));
        assertThat(filled.get("lines").get(0).get("enteredUnitPrice").decimalValue()).isEqualByComparingTo("85");
        assertThat(filled.get("lines").get(0).get("lineTotal").decimalValue()).isEqualByComparingTo("850");

        JsonNode overridden = body(orderAt("2026-09-22T09:00:00Z", ",\"unitPrice\":83"));
        assertThat(overridden.get("lines").get(0).get("enteredUnitPrice").decimalValue()).isEqualByComparingTo("83");

        JsonNode suggestion = body(suggest());
        assertThat(suggestion.get("unitPrice").decimalValue()).isEqualByComparingTo("85");
        assertThat(suggestion.get("source").stringValue()).isEqualTo("CUSTOMER");
    }

    @Test
    @DisplayName("a new price applies from its own moment on: an order dated before it keeps the old "
            + "price, one after takes the new, and an existing order is never re-priced")
    void priceHistory() throws Exception {
        setPrice("85", "2026-09-01T00:00:00Z");
        JsonNode before = body(orderAt("2026-09-20T09:00:00Z", ""));
        setPrice("88", "2026-09-21T00:00:00Z");

        JsonNode datedBefore = body(orderAt("2026-09-20T12:00:00Z", ""));
        JsonNode datedAfter = body(orderAt("2026-09-22T09:00:00Z", ""));
        assertThat(datedBefore.get("lines").get(0).get("enteredUnitPrice").decimalValue()).isEqualByComparingTo("85");
        assertThat(datedAfter.get("lines").get(0).get("enteredUnitPrice").decimalValue()).isEqualByComparingTo("88");

        JsonNode reread = body(getWith(get(SALES_ORDERS + "/" + before.get("id").stringValue())));
        assertThat(reread.get("lines").get(0).get("enteredUnitPrice").decimalValue()).isEqualByComparingTo("85");

        JsonNode history = body(getWith(get(PRICES).param("organizationId", organization.toString())
                .param("customerId", customer.toString())));
        assertThat(history).hasSize(2);
        assertThat(history.get(0).get("unitPrice").decimalValue()).isEqualByComparingTo("88");
    }

    @Test
    @DisplayName("no customer price falls back to the catalog price; neither is a named 400")
    void catalogFallbackAndNone() throws Exception {
        MvcResult none = suggest();
        assertThat(none.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(none).get("code").stringValue()).isEqualTo("SALES.PRICE_REQUIRED");
        MvcResult orderWithoutAnyPrice = orderAt("2026-09-22T09:00:00Z", "");
        assertThat(orderWithoutAnyPrice.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(orderWithoutAnyPrice).get("code").stringValue()).isEqualTo("SALES.PRICE_REQUIRED");

        jdbc.update("INSERT INTO catalog.price_list (organization_id, product_id, price) VALUES (?, ?, 95)",
                organization, milk);
        JsonNode catalog = body(suggest());
        assertThat(catalog.get("unitPrice").decimalValue()).isEqualByComparingTo("95");
        assertThat(catalog.get("source").stringValue()).isEqualTo("CATALOG");
    }

    @Test
    @DisplayName("replaying a price with the same Idempotency-Key records it once (Test 5)")
    void replayRecordsOnce() throws Exception {
        String key = UUID.randomUUID().toString();
        String content = """
                {"organizationId":"%s","customerId":"%s","productId":"%s","uomId":"%s","unitPrice":85}
                """.formatted(organization, customer, milk, litre);
        for (int i = 0; i < 2; i++) {
            mvc.perform(post(PRICES).header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", key)
                    .contentType(MediaType.APPLICATION_JSON).content(content)).andReturn();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales.customer_price WHERE customer_id = ?",
                Integer.class, customer)).isOne();
    }

    @Test
    @DisplayName("prices are append-only at the database (Test 7)")
    void appendOnly() throws Exception {
        setPrice("85", null);
        assertThatThrownBy(() -> jdbc.update("UPDATE sales.customer_price SET unit_price = 1 WHERE customer_id = ?",
                customer)).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM sales.customer_price WHERE customer_id = ?", customer))
                .hasMessageContaining("append-only");
    }

    @Test
    @DisplayName("setting a price needs SALES.MANAGE_PRICES; another organization's customer is 404 (Test 6)")
    void permissionAndScope() throws Exception {
        UUID reader = TestIdentities.account(jdbc, "reader", organization);
        TestIdentities.assign(jdbc, reader, TestIdentities.role(jdbc, "SRD", "Reader", organization, "SALES.READ"),
                "ORGANIZATION", organization);
        MvcResult forbidden = mvc.perform(post(PRICES)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.issue(PrincipalType.STAFF, reader))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"organizationId":"%s","customerId":"%s","productId":"%s","uomId":"%s","unitPrice":85}
                                """.formatted(organization, customer, milk, litre)))
                .andReturn();
        assertThat(forbidden.getResponse().getStatus()).isEqualTo(403);

        UUID foreign = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name)
                VALUES (?, ?, 'Foreign') RETURNING id
                """, UUID.class, TestIdentities.organization(jdbc, "FOR"), unique("F"));
        MvcResult foreignHistory = getWith(get(PRICES).param("organizationId", organization.toString())
                .param("customerId", foreign.toString()));
        MvcResult fakeHistory = getWith(get(PRICES).param("organizationId", organization.toString())
                .param("customerId", UUID.randomUUID().toString()));
        assertThat(foreignHistory.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(foreignHistory).get("code").stringValue())
                .isEqualTo(body(fakeHistory).get("code").stringValue())
                .isEqualTo("SALES.CUSTOMER_NOT_FOUND");
    }

    @Test
    @DisplayName("the customer's own price beats the catalog's, on the order and in the suggestion")
    void customerPriceBeatsCatalog() throws Exception {
        jdbc.update("INSERT INTO catalog.price_list (organization_id, product_id, price) VALUES (?, ?, 95)",
                organization, milk);
        setPrice("85", "2026-09-01T00:00:00Z");

        JsonNode filled = body(orderAt("2026-09-22T09:00:00Z", ""));
        assertThat(filled.get("lines").get(0).get("enteredUnitPrice").decimalValue()).isEqualByComparingTo("85");
        JsonNode suggestion = body(suggest());
        assertThat(suggestion.get("unitPrice").decimalValue()).isEqualByComparingTo("85");
        assertThat(suggestion.get("source").stringValue()).isEqualTo("CUSTOMER");
    }

    @Test
    @DisplayName("a second price from exactly the same moment is a named 409, and the first stands")
    void samePriceMomentIsNamed() throws Exception {
        assertThat(setPrice("85", "2026-09-01T00:00:00Z").getResponse().getStatus()).isEqualTo(201);
        MvcResult again = setPrice("86", "2026-09-01T00:00:00Z");
        assertThat(again.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(again).get("code").stringValue()).isEqualTo("SALES.CUSTOMER_PRICE_EXISTS");
        assertThat(jdbc.queryForObject("SELECT unit_price FROM sales.customer_price WHERE customer_id = ?",
                java.math.BigDecimal.class, customer)).isEqualByComparingTo("85");
    }

    @Test
    @DisplayName("a caller from another organization gets the same 404 as for a customer or number that "
            + "does not exist — price history, suggestion and phone lookup alike (Test 6)")
    void otherOrganizationIsNotFound() throws Exception {
        jdbc.update("UPDATE customer.customer SET phone = '01711000000' WHERE id = ?", customer);
        setPrice("85", "2026-09-01T00:00:00Z");
        UUID elsewhere = TestIdentities.organization(jdbc, "ELS");
        UUID outsider = TestIdentities.account(jdbc, "outsider", elsewhere);
        TestIdentities.assign(jdbc, outsider, TestIdentities.role(jdbc, "OUT", "Outsider", elsewhere,
                "SALES.READ", "CUSTOMER.READ"), "ORGANIZATION", elsewhere);
        String outsiderBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, outsider);

        MvcResult history = mvc.perform(get(PRICES).header(HttpHeaders.AUTHORIZATION, outsiderBearer)
                .param("organizationId", organization.toString()).param("customerId", customer.toString())).andReturn();
        MvcResult suggestion = mvc.perform(get(SUGGEST).header(HttpHeaders.AUTHORIZATION, outsiderBearer)
                .param("organizationId", organization.toString()).param("customerId", customer.toString())
                .param("productId", milk.toString()).param("uomId", litre.toString())).andReturn();
        MvcResult fake = getWith(get(PRICES).param("organizationId", organization.toString())
                .param("customerId", UUID.randomUUID().toString()));
        for (MvcResult result : List.of(history, suggestion)) {
            assertThat(result.getResponse().getStatus()).isEqualTo(404);
            assertThat(body(result).get("code").stringValue()).isEqualTo(body(fake).get("code").stringValue());
        }

        MvcResult lookup = mvc.perform(get("/api/v1/customers/lookup").header(HttpHeaders.AUTHORIZATION, outsiderBearer)
                .param("organizationId", organization.toString()).param("phone", "01711000000")).andReturn();
        MvcResult nobody = getWith(get("/api/v1/customers/lookup")
                .param("organizationId", organization.toString()).param("phone", "01799999999"));
        assertThat(lookup.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(lookup).get("code").stringValue()).isEqualTo(body(nobody).get("code").stringValue())
                .isEqualTo("CUSTOMER.NOT_FOUND");
    }

    @Test
    @DisplayName("a price in an archived unit is a named 409, and nothing is recorded")
    void archivedUnitIsRefused() throws Exception {
        UUID crate = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name, status) VALUES (?, 'Crate', 'ARCHIVED') RETURNING id
                """, UUID.class, unique("CR"));
        MvcResult refused = postJson(PRICES, """
                {"organizationId":"%s","customerId":"%s","productId":"%s","uomId":"%s","unitPrice":85}
                """.formatted(organization, customer, milk, crate));
        assertThat(refused.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(refused).get("code").stringValue()).isEqualTo("SALES.UOM_INACTIVE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales.customer_price WHERE customer_id = ?",
                Integer.class, customer)).isZero();
    }
}
