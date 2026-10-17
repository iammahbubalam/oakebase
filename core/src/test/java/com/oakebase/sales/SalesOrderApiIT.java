package com.oakebase.sales;

import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.platform.api.web.Cursor;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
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
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * HTTP vertical slice for {@code SalesOrder}'s own lifecycle — create (including the validation
 * every posting site in this module shares: active location/stock location/product), confirm (credit
 * check + reservation), cancel, and the keyset-paginated list endpoint. {@code
 * cancel}/{@code close}'s downstream interaction with a real {@code Delivery} lives in {@code
 * SalesInvoiceApiIT} instead, which already has delivery/accounting fixtures set up. Fixtures are
 * raw SQL, never built through a service, same reasoning every other {@code *ApiIT} in this
 * codebase already gives.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("sales order API")
class SalesOrderApiIT extends AbstractIntegrationTest {

    private static final String SALES_ORDERS = "/api/v1/sales-orders";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private String bearer;
    private UUID organization;
    private UUID location;
    private UUID baseUom;
    private UUID product;
    private UUID customer;
    private UUID limitedCustomer;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Dairy Co') RETURNING id
                """, UUID.class, unique("SO"));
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
                INSERT INTO inventory.stock_balance (location_id, product_id, quantity_on_hand)
                VALUES (?, ?, 1000)
                """, location, product);

        customer = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop A')
                RETURNING id
                """, UUID.class, organization, unique("CUST"));

        limitedCustomer = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name, credit_limit)
                VALUES (?, ?, 'Shop B', 500.0000) RETURNING id
                """, UUID.class, organization, unique("CUSTB"));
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

    private Statistics statistics() {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        return statistics;
    }

    private JsonNode createOrder(UUID customerId, String quantity, String unitPrice) throws Exception {
        MvcResult result = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":%s,"unitPrice":%s}]}
                """.formatted(organization, location, customerId, product, baseUom,
                quantity, unitPrice));
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result);
    }

    @Test
    @DisplayName("create starts DRAFT, lines numbered from 1")
    void createStartsDraft() throws Exception {
        JsonNode order = createOrder(customer, "10", "70.0000");
        assertThat(order.get("status").stringValue()).isEqualTo("DRAFT");
        assertThat(order.get("lines").get(0).get("orderedQuantity").asDecimal())
                .isEqualByComparingTo("10");
    }

    @Test
    @DisplayName("confirm checks credit (unlimited when no limit set), reserves stock, moves to CONFIRMED")
    void confirmChecksCreditAndReserves() throws Exception {
        JsonNode order = createOrder(customer, "10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());

        MvcResult confirmed = perform(post(SALES_ORDERS + "/" + orderId + "/confirm")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(confirmed.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(confirmed).get("status").stringValue()).isEqualTo("CONFIRMED");

        assertThat(jdbc.queryForObject(
                "select quantity_reserved from inventory.stock_balance where location_id = ? and product_id = ?",
                BigDecimal.class, location, product)).isEqualByComparingTo("10");
    }

    @Test
    @DisplayName("confirming past a customer's credit limit is refused, nothing reserved")
    void confirmOverCreditLimitRefused() throws Exception {
        // limitedCustomer's limit is 500; 10 * 70 = 700 exceeds it.
        JsonNode order = createOrder(limitedCustomer, "10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());

        MvcResult confirmed = perform(post(SALES_ORDERS + "/" + orderId + "/confirm")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(confirmed.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(confirmed).get("code").stringValue()).isEqualTo("SALES.CREDIT_LIMIT_EXCEEDED");

        assertThat(jdbc.queryForObject(
                "select quantity_reserved from inventory.stock_balance where location_id = ? and product_id = ?",
                BigDecimal.class, location, product)).isEqualByComparingTo("0");
        JsonNode reread = body(perform(get(SALES_ORDERS + "/" + orderId)).andReturn());
        assertThat(reread.get("status").stringValue()).isEqualTo("DRAFT");
    }

    @Test
    @DisplayName("a sale exactly at the credit limit is accepted")
    void confirmExactlyAtCreditLimitAccepted() throws Exception {
        JsonNode order = createOrder(limitedCustomer, "5", "100.0000"); // 500, exactly the limit
        UUID orderId = UUID.fromString(order.get("id").stringValue());

        MvcResult confirmed = perform(post(SALES_ORDERS + "/" + orderId + "/confirm")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(confirmed.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(confirmed).get("status").stringValue()).isEqualTo("CONFIRMED");
    }

    @Test
    @DisplayName("cancel works from DRAFT; cancelling twice is refused")
    void cancelFromDraft() throws Exception {
        JsonNode order = createOrder(customer, "10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());

        MvcResult cancelled = perform(post(SALES_ORDERS + "/" + orderId + "/cancel")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(cancelled.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(cancelled).get("status").stringValue()).isEqualTo("CANCELLED");

        MvcResult second = perform(post(SALES_ORDERS + "/" + orderId + "/cancel")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(second.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(second).get("code").stringValue()).isEqualTo("SALES.SALES_ORDER_ALREADY_CANCELLED");
    }

    @Test
    @DisplayName("cancelling a CONFIRMED order releases its stock reservation")
    void cancelReleasesReservation() throws Exception {
        JsonNode order = createOrder(customer, "10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        perform(post(SALES_ORDERS + "/" + orderId + "/confirm").header("Idempotency-Key", key()));
        assertThat(jdbc.queryForObject(
                "select quantity_reserved from inventory.stock_balance where location_id = ? and product_id = ?",
                BigDecimal.class, location, product)).isEqualByComparingTo("10");

        MvcResult cancelled = perform(post(SALES_ORDERS + "/" + orderId + "/cancel")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(cancelled.getResponse().getStatus()).isEqualTo(200);

        assertThat(jdbc.queryForObject(
                "select quantity_reserved from inventory.stock_balance where location_id = ? and product_id = ?",
                BigDecimal.class, location, product)).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject(
                "select count(*) from inventory.stock_reservation where source_doc_id = ? and status = 'ACTIVE'",
                Integer.class, orderId)).isEqualTo(0);
    }

    @Test
    @DisplayName("the credit limit counts other CONFIRMED orders' undelivered value, not just posted AR "
            + "— splitting one over-limit order into two under-limit ones is refused")
    void creditLimitCountsOtherConfirmedOrders() throws Exception {
        jdbc.update("update customer.customer set credit_limit = 1000 where id = ?", customer);
        JsonNode first = createOrder(customer, "10", "70.0000"); // 700
        UUID firstId = UUID.fromString(first.get("id").stringValue());
        MvcResult firstConfirm = perform(post(SALES_ORDERS + "/" + firstId + "/confirm")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(firstConfirm.getResponse().getStatus()).isEqualTo(200);

        JsonNode second = createOrder(customer, "10", "70.0000"); // another 700; 1400 total > 1000
        UUID secondId = UUID.fromString(second.get("id").stringValue());
        MvcResult secondConfirm = perform(post(SALES_ORDERS + "/" + secondId + "/confirm")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(secondConfirm.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(secondConfirm).get("code").stringValue()).isEqualTo("SALES.CREDIT_LIMIT_EXCEEDED");

        JsonNode secondReread = body(perform(get(SALES_ORDERS + "/" + secondId)).andReturn());
        assertThat(secondReread.get("status").stringValue()).isEqualTo("DRAFT");
    }

    @Test
    @DisplayName("replaying the same key on create returns the stored order, creates nothing")
    void replayCreatesNothing() throws Exception {
        String idempotencyKey = key();
        String requestBody = """
                {"organizationId":"%s","locationId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":10,"unitPrice":70.0000}]}
                """.formatted(organization, location, customer, product, baseUom);

        String firstId = body(postJson(SALES_ORDERS, idempotencyKey, requestBody)).get("id").stringValue();
        MvcResult replay = postJson(SALES_ORDERS, idempotencyKey, requestBody);

        assertThat(replay.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(replay).get("id").stringValue()).isEqualTo(firstId);
        assertThat(jdbc.queryForObject(
                "select count(*) from sales.sales_order where organization_id = ? and customer_id = ?",
                Integer.class, organization, customer)).isEqualTo(1);
    }

    @Test
    @DisplayName("the Idempotency-Key header is required on create")
    void missingIdempotencyKeyIs428() throws Exception {
        MvcResult result = postJson(SALES_ORDERS, null, """
                {"organizationId":"%s","locationId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitPrice":70.0000}]}
                """.formatted(organization, location, customer, product, baseUom));
        assertThat(result.getResponse().getStatus()).isEqualTo(428);
    }

    @Test
    @DisplayName("confirming an already-CONFIRMED order a second time (outside idempotency replay) is refused")
    void confirmAlreadyConfirmedOrderRejected() throws Exception {
        JsonNode order = createOrder(customer, "10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        perform(post(SALES_ORDERS + "/" + orderId + "/confirm").header("Idempotency-Key", key()));

        MvcResult second = perform(post(SALES_ORDERS + "/" + orderId + "/confirm")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(second.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(second).get("code").stringValue()).isEqualTo("SALES.SALES_ORDER_NOT_DRAFT");
    }

    @Test
    @DisplayName("creating an order against an archived location, a location, or an archived product is refused")
    void createAgainstInactiveReferencesRejected() throws Exception {
        UUID archivedLocation = TestIdentities.locationOf(jdbc, "STORE", organization, unique("ABR"), "Closed Location", "ARCHIVED", false);
        UUID archivedProduct = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id, status)
                VALUES (?, ?, 'Discontinued', ?, 'ARCHIVED') RETURNING id
                """, UUID.class, organization, unique("APRD"), baseUom);

        MvcResult locationResult = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitPrice":70.0000}]}
                """.formatted(organization, archivedLocation, customer, product, baseUom));
        assertThat(locationResult.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(locationResult).get("code").stringValue()).isEqualTo("SALES.LOCATION_INACTIVE");

        MvcResult productResult = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitPrice":70.0000}]}
                """.formatted(organization, location, customer, archivedProduct, baseUom));
        assertThat(productResult.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(productResult).get("code").stringValue()).isEqualTo("SALES.PRODUCT_INACTIVE");
    }

    @Test
    @DisplayName("GET /sales-orders does not issue one extra statement per order — "
            + "SalesOrderRepository fetch-joins lines instead of lazy-loading them per row")
    void listDoesNotIssueOneQueryPerOrder() throws Exception {
        createOrder(customer, "1", "100.0000");
        Statistics stats = statistics();
        stats.clear();
        MvcResult resultForOne = perform(get(SALES_ORDERS).param("organizationId", organization.toString()))
                .andReturn();
        long statementsForOne = stats.getPrepareStatementCount();
        assertThat(resultForOne.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(resultForOne).get("items")).hasSize(1);

        for (int i = 0; i < 9; i++) {
            createOrder(customer, "1", "100.0000");
        }
        stats.clear();
        MvcResult resultForTen = perform(get(SALES_ORDERS).param("organizationId", organization.toString()))
                .andReturn();
        long statementsForTen = stats.getPrepareStatementCount();
        assertThat(resultForTen.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(resultForTen).get("items")).hasSize(10);
        assertThat(body(resultForTen).get("nextCursor").isNull()).isTrue();

        // Fixed cost (the id page, then one fetch-joined rows query) that does not scale with row
        // count — mirrors purchasing.PurchasingApiIT.listDoesNotIssueOneQueryPerOrder exactly.
        assertThat(statementsForTen).isEqualTo(statementsForOne);
    }

    @Test
    @DisplayName("the list refuses a cursor another list issued, or one whose timestamp does not parse — 400 COMMON.INVALID_CURSOR")
    void listRefusesAForeignOrGarbledCursor() throws Exception {
        String purchaseOrderCursor = Cursor.encode("purchase-orders", Instant.now(), UUID.randomUUID());
        String garbledTimestamp = Cursor.encode("sales-orders", "not-a-time", UUID.randomUUID());

        for (String cursor : List.of(purchaseOrderCursor, garbledTimestamp)) {
            MvcResult result = perform(get(SALES_ORDERS)
                    .param("organizationId", organization.toString())
                    .param("cursor", cursor)).andReturn();
            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            assertThat(body(result).get("code").stringValue()).isEqualTo("COMMON.INVALID_CURSOR");
        }
    }

    @Test
    @DisplayName("the list endpoint keyset-paginates: a page-sized limit returns a cursor, and paging "
            + "through it visits every order exactly once, newest first")
    void listPaginatesWithACursor() throws Exception {
        List<UUID> createdIds = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            JsonNode order = createOrder(customer, "1", "100.0000");
            createdIds.add(UUID.fromString(order.get("id").stringValue()));
        }

        List<UUID> seen = new ArrayList<>();
        String cursor = null;
        for (int page = 0; page < 10 && (page == 0 || cursor != null); page++) {
            MockHttpServletRequestBuilder request = get(SALES_ORDERS)
                    .param("organizationId", organization.toString())
                    .param("limit", "2");
            if (cursor != null) {
                request = request.param("cursor", cursor);
            }
            JsonNode pageBody = body(perform(request).andReturn());
            pageBody.get("items").forEach(entry -> seen.add(UUID.fromString(entry.get("id").stringValue())));

            JsonNode next = pageBody.get("nextCursor");
            cursor = next == null || next.isNull() ? null : next.stringValue();
        }

        List<UUID> expectedNewestFirst = new ArrayList<>(createdIds);
        Collections.reverse(expectedNewestFirst);
        assertThat(seen).containsExactlyElementsOf(expectedNewestFirst);
    }

    @Test
    @DisplayName("the list endpoint filters by status when asked")
    void listFiltersByStatus() throws Exception {
        JsonNode draftOrder = createOrder(customer, "1", "100.0000");
        JsonNode confirmedOrder = createOrder(customer, "1", "100.0000");
        UUID confirmedId = UUID.fromString(confirmedOrder.get("id").stringValue());
        perform(post(SALES_ORDERS + "/" + confirmedId + "/confirm").header("Idempotency-Key", key()));

        JsonNode confirmedOnly = body(perform(get(SALES_ORDERS)
                        .param("organizationId", organization.toString())
                        .param("status", "CONFIRMED"))
                .andReturn());
        List<UUID> confirmedIds = new ArrayList<>();
        confirmedOnly.get("items").forEach(e -> confirmedIds.add(UUID.fromString(e.get("id").stringValue())));
        assertThat(confirmedIds).containsExactly(confirmedId);

        JsonNode draftOnly = body(perform(get(SALES_ORDERS)
                        .param("organizationId", organization.toString())
                        .param("status", "DRAFT"))
                .andReturn());
        List<UUID> draftIds = new ArrayList<>();
        draftOnly.get("items").forEach(e -> draftIds.add(UUID.fromString(e.get("id").stringValue())));
        assertThat(draftIds).containsExactly(UUID.fromString(draftOrder.get("id").stringValue()));
    }

    @Test
    @DisplayName("confirming a draft order for a customer archived after it was created is refused, "
            + "not silently given unlimited credit — definition-of-done-auditor, third pass, live: "
            + "CreditPolicyQuery.creditLimitOf returns empty for an archived customer exactly like it "
            + "does for one with no limit configured, and the credit check used to read both the "
            + "same way, letting an archived customer's draft confirm and deliver in full")
    void confirmForArchivedCustomerRejected() throws Exception {
        jdbc.update("update customer.customer set credit_limit = 1000 where id = ?", customer);
        JsonNode order = createOrder(customer, "50", "100.0000"); // 5000, well past the 1000 limit
        UUID orderId = UUID.fromString(order.get("id").stringValue());

        jdbc.update("update customer.customer set status = 'ARCHIVED' where id = ?", customer);

        MvcResult confirmed = perform(post(SALES_ORDERS + "/" + orderId + "/confirm")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(confirmed.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(confirmed).get("code").stringValue()).isEqualTo("SALES.CUSTOMER_INACTIVE");

        assertThat(jdbc.queryForObject(
                "select quantity_reserved from inventory.stock_balance where location_id = ? and product_id = ?",
                BigDecimal.class, location, product)).isEqualByComparingTo("0");
        JsonNode reread = body(perform(get(SALES_ORDERS + "/" + orderId)).andReturn());
        assertThat(reread.get("status").stringValue()).isEqualTo("DRAFT");
    }

    @Test
    @DisplayName("an order of more than 500 lines is refused at the boundary, before any work is done")
    void moreThanFiveHundredLinesIsRefused() throws Exception {
        String line = "{\"productId\":\"%s\",\"uomId\":\"%s\",\"quantity\":1,\"unitPrice\":1}"
                .formatted(product, baseUom);
        String lines = String.join(",", Collections.nCopies(501, line));

        MvcResult result = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z","lines":[%s]}
                """.formatted(organization, location, customer, lines));

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(result).get("code").stringValue()).isEqualTo("COMMON.VALIDATION_FAILED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales.sales_order WHERE customer_id = ?",
                Integer.class, customer)).isZero();
    }

    // ---------------------------------------------------------------- the day an order is for (core plan 32)

    private static final java.time.ZoneId DHAKA = java.time.ZoneId.of("Asia/Dhaka");

    /** A hand-made order, priced or not (a null {@code unitPrice} leaves the price to the price book), for a given day or none. */
    private MvcResult orderFor(String occurredAt, String scheduledFor, String unitPrice, String idempotencyKey) throws Exception {
        return postJson(SALES_ORDERS, idempotencyKey, """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"%s"%s,
                 "lines":[{"productId":"%s","uomId":"%s","quantity":5%s}]}
                """.formatted(organization, location, customer, occurredAt,
                scheduledFor == null ? "" : ",\"scheduledFor\":\"" + scheduledFor + "\"",
                product, baseUom, unitPrice == null ? "" : ",\"unitPrice\":" + unitPrice));
    }

    private long orderCount() {
        return jdbc.queryForObject("SELECT count(*) FROM sales.sales_order WHERE organization_id = ?", Long.class, organization);
    }

    @Test
    @DisplayName("an order can say which day it is for: stored, echoed, and a hand-made order has no template")
    void storesTheDeliveryDay() throws Exception {
        MvcResult result = orderFor("2026-09-22T09:00:00Z", "2026-09-23", "70", key());
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
        JsonNode order = body(result);
        assertThat(order.get("scheduledFor").stringValue()).isEqualTo("2026-09-23");
        assertThat(order.get("occurredAt").stringValue()).startsWith("2026-09-22T09:00");
        assertThat(order.get("sourceTemplateId").isNull()).isTrue();
        assertThat(jdbc.queryForObject("SELECT scheduled_for::text FROM sales.sales_order WHERE id = ?::uuid", String.class,
                order.get("id").stringValue())).isEqualTo("2026-09-23");
    }

    @Test
    @DisplayName("left out, the order has no particular day and behaves exactly as before")
    void noDeliveryDayIsUnchanged() throws Exception {
        JsonNode order = body(orderFor("2026-09-22T09:00:00Z", null, "70", key()));
        assertThat(order.get("scheduledFor").isNull()).isTrue();
    }

    @Test
    @DisplayName("a delivery day before the day the order is taken, or more than a year after it, is refused and nothing is written")
    void refusesImpossibleDays() throws Exception {
        long before = orderCount();
        for (String day : new String[] {"2026-09-21", "2027-09-24", "2030-01-01"}) {
            MvcResult result = orderFor("2026-09-22T09:00:00Z", day, "70", key());
            assertThat(result.getResponse().getStatus()).as(day).isEqualTo(422);
            assertThat(body(result).get("code").stringValue()).as(day).isEqualTo("SALES.DELIVERY_DATE_INVALID");
        }
        assertThat(orderCount()).as("a refused order leaves nothing behind").isEqualTo(before);

        // The edges are in: the same day, and exactly 366 days after.
        assertThat(orderFor("2026-09-22T09:00:00Z", "2026-09-22", "70", key()).getResponse().getStatus()).isEqualTo(201);
        assertThat(orderFor("2026-09-22T09:00:00Z", "2027-09-23", "70", key()).getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    @DisplayName("the order's day is the organization's: 18:30 UTC is already the next day in Dhaka, so the same UTC date is 'before' it")
    void judgedInTheOrganizationsTimezone() throws Exception {
        MvcResult result = orderFor("2026-09-22T18:30:00Z", "2026-09-22", "70", key());
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(orderFor("2026-09-22T18:30:00Z", "2026-09-23", "70", key()).getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    @DisplayName("a retried create with the same key and body makes one order; the same key with another day is a conflict")
    void idempotentWithTheDay() throws Exception {
        String key = key();
        long before = orderCount();
        JsonNode first = body(orderFor("2026-09-22T09:00:00Z", "2026-09-23", "70", key));
        JsonNode again = body(orderFor("2026-09-22T09:00:00Z", "2026-09-23", "70", key));
        assertThat(again.get("id").stringValue()).isEqualTo(first.get("id").stringValue());
        assertThat(orderCount()).isEqualTo(before + 1);

        MvcResult different = orderFor("2026-09-22T09:00:00Z", "2026-09-24", "70", key);
        assertThat(different.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(different).get("code").stringValue()).isEqualTo("COMMON.IDEMPOTENCY_KEY_CONFLICT");
    }

    @Test
    @DisplayName("two hand-made orders for one customer and day do not collide with the standing-order uniqueness")
    void handMadeOrdersMayShareADay() throws Exception {
        assertThat(orderFor("2026-09-22T09:00:00Z", "2026-09-23", "70", key()).getResponse().getStatus()).isEqualTo(201);
        assertThat(orderFor("2026-09-22T10:00:00Z", "2026-09-23", "70", key()).getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    @DisplayName("a line sent without a price takes the price in force on the delivery day, not the day the order was taken")
    void unpricedLineIsPricedOnTheDeliveryDay() throws Exception {
        java.time.Instant now = java.time.Instant.now();
        java.time.LocalDate today = now.atZone(DHAKA).toLocalDate();
        jdbc.update("""
                INSERT INTO sales.customer_price (organization_id, customer_id, product_id, uom_id, unit_price, effective_from)
                VALUES (?, ?, ?, ?, 85, TIMESTAMPTZ '2020-01-01 00:00:00+00'),
                       (?, ?, ?, ?, 95, ?)
                """, organization, customer, product, baseUom,
                organization, customer, product, baseUom,
                java.sql.Timestamp.from(today.plusDays(5).atStartOfDay(DHAKA).toInstant()));

        assertThat(enteredPrice(orderFor(now.toString(), null, null, key())))
                .as("no delivery day: the price at the order's date").isEqualByComparingTo("85");
        assertThat(enteredPrice(orderFor(now.toString(), today.plusDays(2).toString(), null, key())))
                .as("delivery before the new price starts").isEqualByComparingTo("85");
        assertThat(enteredPrice(orderFor(now.toString(), today.plusDays(10).toString(), null, key())))
                .as("delivery after the new price starts").isEqualByComparingTo("95");
        assertThat(enteredPrice(orderFor(now.toString(), today.plusDays(10).toString(), "70", key())))
                .as("a price that was sent always wins").isEqualByComparingTo("70");
    }

    /** The entered unit price of the first line of a just-created order. */
    private java.math.BigDecimal enteredPrice(MvcResult created) throws Exception {
        assertThat(created.getResponse().getStatus()).as(created.getResponse().getContentAsString()).isEqualTo(201);
        return body(created).get("lines").get(0).get("enteredUnitPrice").asDecimal();
    }

    @Test
    @DisplayName("a client cannot link a hand-made order to a standing order: only preparing a draft does that (a foreign template id would occupy its slot)")
    void aClientCannotNameATemplate() throws Exception {
        UUID someonesTemplate = UUID.randomUUID();
        long before = orderCount();
        MvcResult order = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"2026-09-22T09:00:00Z",
                 "scheduledFor":"2026-09-23","sourceTemplateId":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":5,"unitPrice":70}]}
                """.formatted(organization, location, customer, someonesTemplate, product, baseUom));
        assertThat(order.getResponse().getStatus()).as(order.getResponse().getContentAsString()).isEqualTo(400);
        assertThat(orderCount()).as("nothing written").isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales.sales_order WHERE source_template_id = ?", Long.class, someonesTemplate))
                .isZero();

        MvcResult quick = postJson(SALES_ORDERS + "/quick-sale", key(), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"2026-09-22T09:00:00Z",
                 "sourceTemplateId":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitPrice":70}]}
                """.formatted(organization, location, customer, someonesTemplate, product, baseUom));
        assertThat(quick.getResponse().getStatus()).as(quick.getResponse().getContentAsString()).isEqualTo(400);
        assertThat(orderCount()).isEqualTo(before);
    }

    @Test
    @DisplayName("an order for tomorrow is in tomorrow's demand and not today's; one with no day is today's")
    void theDemandViewFollowsTheDeliveryDay() throws Exception {
        java.time.Instant now = java.time.Instant.now();
        java.time.LocalDate today = now.atZone(DHAKA).toLocalDate();
        orderFor(now.toString(), today.plusDays(1).toString(), "70", key());      // 5 L, for tomorrow
        orderFor(now.toString(), null, "70", key());                                // 5 L, for today

        assertThat(drafted(today)).isEqualByComparingTo("5");
        assertThat(drafted(today.plusDays(1))).isEqualByComparingTo("5");
        assertThat(drafted(today.plusDays(2))).isEqualByComparingTo("0");
    }

    private java.math.BigDecimal drafted(java.time.LocalDate day) throws Exception {
        MvcResult result = perform(get("/api/v1/sales/demand").param("organizationId", organization.toString())
                .param("date", day.toString())).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        for (JsonNode row : body(result).get("rows")) {
            if (row.get("product").get("id").stringValue().equals(product.toString())) {
                return row.get("drafted").asDecimal();
            }
        }
        return java.math.BigDecimal.ZERO;
    }
}
