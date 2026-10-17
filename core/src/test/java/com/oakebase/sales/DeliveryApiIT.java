package com.oakebase.sales;

import com.oakebase.accounting.api.query.LedgerQuery;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * HTTP vertical slice for {@code Delivery} — confirms the reservation taken at
 * {@code SalesOrder.confirm()} is actually drawn down, {@code Dr COGS / Cr Inventory} posts at the
 * cost the stock ledger itself carried, and the FEFO split {@code ReservationService.reserve} can
 * produce across more than one batch is correctly walked back into more than one
 * {@code DeliveryLine} for a single requested order line. Fixtures are raw SQL, never built through
 * a service, same reasoning every other {@code *ApiIT} in this codebase already gives.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("delivery API")
class DeliveryApiIT extends AbstractIntegrationTest {

    private static final String SALES_ORDERS = "/api/v1/sales-orders";
    private static final String DELIVERIES = "/api/v1/deliveries";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private LedgerQuery ledger;

    private String bearer;
    private UUID organization;
    private UUID location;
    private UUID baseUom;
    private UUID product;
    private UUID customer;
    private UUID cogsAccount;
    private UUID inventoryAccount;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Dairy Co') RETURNING id
                """, UUID.class, unique("DL"));
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));

        location = TestIdentities.locationOf(jdbc, "STORE", organization, unique("BR"), "HQ", null, false);


        baseUom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id
                """, UUID.class, unique("L"));

        product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, organization, unique("MILK"), baseUom);

        jdbc.update("""
                INSERT INTO inventory.stock_balance (location_id, product_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, 1000, 50.0000)
                """, location, product);

        customer = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop A')
                RETURNING id
                """, UUID.class, organization, unique("CUST"));

        cogsAccount = account("5000", "COGS", "EXPENSE", "DEBIT", "COGS");
        inventoryAccount = account("1300", "Inventory", "ASSET", "DEBIT", "INVENTORY");

        UUID fiscalYear = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, '2026-2027', DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, organization);
        jdbc.update("""
                INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on)
                VALUES (?, 1, DATE '2026-07-01', DATE '2027-06-30')
                """, fiscalYear);
    }

    private UUID account(String code, String name, String type, String normal, String role) {
        return jdbc.queryForObject("""
                INSERT INTO accounting.account
                    (organization_id, code, name, account_type, normal_balance, role)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, organization, code, name, type, normal, role);
    }

    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer));
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private MvcResult postJson(String path, String key, String contentJson) throws Exception {
        MockHttpServletRequestBuilder request = post(path)
                .contentType(MediaType.APPLICATION_JSON).content(contentJson);
        if (key != null) {
            request = request.header("Idempotency-Key", key);
        }
        return perform(request).andReturn();
    }

    private String key() {
        return UUID.randomUUID().toString();
    }

    private JsonNode createAndConfirmOrder(UUID customerId, UUID productId, String quantity,
                                           String unitPrice) throws Exception {
        MvcResult created = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":%s,"unitPrice":%s}]}
                """.formatted(organization, location, customerId, productId, baseUom,
                quantity, unitPrice));
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        JsonNode order = body(created);
        UUID orderId = UUID.fromString(order.get("id").stringValue());

        MvcResult confirmed = perform(post(SALES_ORDERS + "/" + orderId + "/confirm")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(confirmed.getResponse().getStatus()).isEqualTo(200);
        return body(confirmed);
    }

    private MvcResult deliver(UUID orderId, UUID orderLineId, String quantity) throws Exception {
        return postJson(DELIVERIES, key(), """
                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z","memo":"t",
                 "lines":[{"salesOrderLineId":"%s","quantity":%s}]}
                """.formatted(orderId, orderLineId, quantity));
    }

    @Test
    @DisplayName("partial then full delivery draws down the reservation, posts Dr COGS/Cr Inventory "
            + "at the reserved cost, and moves the order CONFIRMED -> PARTIALLY_DELIVERED -> DELIVERED")
    void partialThenFullDeliveryGoldenPath() throws Exception {
        JsonNode order = createAndConfirmOrder(customer, product, "10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());

        MvcResult firstDelivery = deliver(orderId, lineId, "6");
        assertThat(firstDelivery.getResponse().getStatus()).isEqualTo(201);
        JsonNode delivery1 = body(firstDelivery);
        JsonNode line1 = delivery1.get("lines").get(0);
        assertThat(line1.get("quantity").asDecimal()).isEqualByComparingTo("6");
        assertThat(line1.get("unitCost").asDecimal()).isEqualByComparingTo("50.0000");
        assertThat(line1.get("batchId").isNull()).isTrue();

        assertThat(ledger.accountBalance(cogsAccount, null)).isEqualByComparingTo("300.0000");
        assertThat(ledger.accountBalance(inventoryAccount, null)).isEqualByComparingTo("-300.0000");
        assertThat(jdbc.queryForObject(
                "select quantity_on_hand from inventory.stock_balance where location_id = ? and product_id = ?",
                BigDecimal.class, location, product)).isEqualByComparingTo("994");
        assertThat(jdbc.queryForObject(
                "select quantity_reserved from inventory.stock_balance where location_id = ? and product_id = ?",
                BigDecimal.class, location, product)).isEqualByComparingTo("4");

        JsonNode afterFirst = body(perform(get(SALES_ORDERS + "/" + orderId)).andReturn());
        assertThat(afterFirst.get("status").stringValue()).isEqualTo("PARTIALLY_DELIVERED");
        assertThat(afterFirst.get("lines").get(0).get("deliveredQuantity").asDecimal())
                .isEqualByComparingTo("6");

        MvcResult secondDelivery = deliver(orderId, lineId, "4");
        assertThat(secondDelivery.getResponse().getStatus()).isEqualTo(201);

        assertThat(ledger.accountBalance(cogsAccount, null)).isEqualByComparingTo("500.0000");
        assertThat(ledger.accountBalance(inventoryAccount, null)).isEqualByComparingTo("-500.0000");
        assertThat(jdbc.queryForObject(
                "select quantity_reserved from inventory.stock_balance where location_id = ? and product_id = ?",
                BigDecimal.class, location, product)).isEqualByComparingTo("0");

        JsonNode afterSecond = body(perform(get(SALES_ORDERS + "/" + orderId)).andReturn());
        assertThat(afterSecond.get("status").stringValue()).isEqualTo("DELIVERED");
        assertThat(afterSecond.get("lines").get(0).get("deliveredQuantity").asDecimal())
                .isEqualByComparingTo("10");

        assertThat(ledger.trialBalance(organization, null, null).stream()
                        .map(row -> row.net()).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("the order and the delivery say where to deliver to - the customer's best mapped address - and null while no address has a point (core plan 31)")
    void ordersAndDeliveriesCarryTheDeliveryPoint() throws Exception {
        JsonNode order = createAndConfirmOrder(customer, product, "2", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
        assertThat(order.get("deliveryPoint").isNull()).as("no address has a point yet").isTrue();
        JsonNode delivery = body(deliver(orderId, lineId, "1"));
        UUID deliveryId = UUID.fromString(delivery.get("id").stringValue());
        assertThat(delivery.get("deliveryPoint").isNull()).isTrue();

        jdbc.update("""
                INSERT INTO customer.customer_address
                    (customer_id, address_type, is_default, latitude, longitude, point_source, point_set_at)
                VALUES (?, 'SHIPPING', true, 23.7806, 90.4150, 'MANUAL', now())
                """, customer);

        JsonNode orderAfter = body(perform(get(SALES_ORDERS + "/" + orderId)).andReturn());
        assertThat(orderAfter.get("deliveryPoint").get("latitude").asDecimal()).isEqualByComparingTo("23.7806");
        assertThat(orderAfter.get("deliveryPoint").get("longitude").asDecimal()).isEqualByComparingTo("90.4150");
        JsonNode deliveryAfter = body(perform(get(DELIVERIES + "/" + deliveryId)).andReturn());
        assertThat(deliveryAfter.get("deliveryPoint").get("latitude").asDecimal()).isEqualByComparingTo("23.7806");
    }

    @Test
    @DisplayName("delivering more than a line's remaining quantity is refused, nothing written")
    void overDeliveryRejected() throws Exception {
        JsonNode order = createAndConfirmOrder(customer, product, "10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());

        MvcResult result = deliver(orderId, lineId, "11");
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(result).get("code").stringValue()).isEqualTo("SALES.OVER_DELIVERY");

        assertThat(jdbc.queryForObject("select count(*) from sales.delivery where sales_order_id = ?",
                Integer.class, orderId)).isEqualTo(0);
        assertThat(jdbc.queryForObject(
                "select quantity_reserved from inventory.stock_balance where location_id = ? and product_id = ?",
                BigDecimal.class, location, product)).isEqualByComparingTo("10");
        JsonNode reread = body(perform(get(SALES_ORDERS + "/" + orderId)).andReturn());
        assertThat(reread.get("status").stringValue()).isEqualTo("CONFIRMED");
    }

    @Test
    @DisplayName("one delivery naming the same order line twice is merged, not raced against itself "
            + "into a raw database constraint violation")
    void sameOrderLineTwiceInOneDeliveryIsMerged() throws Exception {
        JsonNode order = createAndConfirmOrder(customer, product, "10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());

        MvcResult result = postJson(DELIVERIES, key(), """
                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"salesOrderLineId":"%s","quantity":4},{"salesOrderLineId":"%s","quantity":3}]}
                """.formatted(orderId, lineId, lineId));
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode delivery = body(result);
        assertThat(delivery.get("lines")).hasSize(1);
        assertThat(delivery.get("lines").get(0).get("quantity").asDecimal()).isEqualByComparingTo("7");

        JsonNode afterDelivery = body(perform(get(SALES_ORDERS + "/" + orderId)).andReturn());
        assertThat(afterDelivery.get("lines").get(0).get("deliveredQuantity").asDecimal())
                .isEqualByComparingTo("7");
    }

    @Test
    @DisplayName("a FEFO reservation split across two batches at confirm() is walked back into two "
            + "delivery lines for one requested order line, each at its own batch's cost")
    void fefoSplitProducesMultipleDeliveryLines() throws Exception {
        UUID batchProduct = jdbc.queryForObject("""
                INSERT INTO catalog.product
                    (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days)
                VALUES (?, ?, 'Ghee', ?, true, 90) RETURNING id
                """, UUID.class, organization, unique("GHEE"), baseUom);

        // Relative to today: a reservation's hold lasts days, and FEFO skips a batch that expires inside it,
        // so fixed calendar dates here turn this test red the day they come within reach.
        UUID earlyBatch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, manufactured_on, expires_on)
                VALUES (?, ?, CURRENT_DATE - 60, CURRENT_DATE + 30) RETURNING id
                """, UUID.class, batchProduct, unique("LOT-EARLY"));
        UUID lateBatch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, manufactured_on, expires_on)
                VALUES (?, ?, CURRENT_DATE - 30, CURRENT_DATE + 120) RETURNING id
                """, UUID.class, batchProduct, unique("LOT-LATE"));

        // Early batch only has 5 on hand, at a different cost than the late one — proves both the
        // split itself and that each resulting DeliveryLine carries its own batch's own cost.
        jdbc.update("""
                INSERT INTO inventory.stock_balance (location_id, product_id, batch_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, ?, 5, 200.0000)
                """, location, batchProduct, earlyBatch);
        jdbc.update("""
                INSERT INTO inventory.stock_balance (location_id, product_id, batch_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, ?, 20, 220.0000)
                """, location, batchProduct, lateBatch);

        // Requesting 8 must draw 5 from the early batch (FEFO) and 3 from the late one.
        JsonNode order = createAndConfirmOrder(customer, batchProduct, "8", "300.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());

        assertThat(jdbc.queryForObject("""
                select count(*) from inventory.stock_reservation
                where source_doc_type = 'SALES_ORDER' and source_doc_id = ? and status = 'ACTIVE'
                """, Integer.class, orderId)).isEqualTo(2);

        MvcResult result = deliver(orderId, lineId, "8");
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode delivery = body(result);
        assertThat(delivery.get("lines")).hasSize(2);

        BigDecimal totalQuantity = BigDecimal.ZERO;
        BigDecimal totalCost = BigDecimal.ZERO;
        for (JsonNode line : delivery.get("lines")) {
            totalQuantity = totalQuantity.add(line.get("quantity").asDecimal());
            totalCost = totalCost.add(line.get("quantity").asDecimal()
                    .multiply(line.get("unitCost").asDecimal()));
        }
        assertThat(totalQuantity).isEqualByComparingTo("8");
        // 5 * 200 + 3 * 220 = 1000 + 660 = 1660
        assertThat(totalCost).isEqualByComparingTo("1660.0000");

        assertThat(ledger.accountBalance(cogsAccount, null)).isEqualByComparingTo("1660.0000");
        assertThat(ledger.accountBalance(inventoryAccount, null)).isEqualByComparingTo("-1660.0000");

        JsonNode afterDelivery = body(perform(get(SALES_ORDERS + "/" + orderId)).andReturn());
        assertThat(afterDelivery.get("status").stringValue()).isEqualTo("DELIVERED");
    }

    @Test
    @DisplayName("delivering against an order still in DRAFT (never confirmed) is refused")
    void deliverAgainstUnconfirmedOrderRejected() throws Exception {
        MvcResult created = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":10,"unitPrice":70.0000}]}
                """.formatted(organization, location, customer, product, baseUom));
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        JsonNode order = body(created);
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());

        MvcResult result = deliver(orderId, lineId, "5");
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(result).get("code").stringValue()).isEqualTo("SALES.SALES_ORDER_NOT_CONFIRMED");
        assertThat(jdbc.queryForObject("select count(*) from sales.delivery where sales_order_id = ?",
                Integer.class, orderId)).isEqualTo(0);
    }

    @Test
    @DisplayName("delivering against a line id that doesn't belong to the order is refused")
    void deliverAgainstUnknownLineRejected() throws Exception {
        JsonNode order = createAndConfirmOrder(customer, product, "10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());

        MvcResult result = deliver(orderId, UUID.randomUUID(), "5");
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(result).get("code").stringValue()).isEqualTo("SALES.SALES_ORDER_LINE_NOT_FOUND");
        assertThat(jdbc.queryForObject("select count(*) from sales.delivery where sales_order_id = ?",
                Integer.class, orderId)).isEqualTo(0);
    }
}
