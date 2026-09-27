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
 * HTTP vertical slice for {@code SalesInvoice} and {@code Delivery.reverse()} — the golden path
 * order -> confirm -> deliver -> invoice posts {@code Dr AR_CONTROL / Cr Sales Revenue} for the
 * billed amount with trial balance zero; a delivery not yet invoiced can be reversed (stock and
 * COGS/Inventory unwind); a delivery with at least one invoiced line cannot (plan 14's own
 * {@code DELIVERY_ALREADY_INVOICED} guard, learned from {@code GoodsReceipt}'s history). Fixtures
 * are raw SQL, never built through a service, same reasoning every other {@code *ApiIT} in this
 * codebase already gives.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("sales invoice API")
class SalesInvoiceApiIT extends AbstractIntegrationTest {

    private static final String SALES_ORDERS = "/api/v1/sales-orders";
    private static final String DELIVERIES = "/api/v1/deliveries";
    private static final String SALES_INVOICES = "/api/v1/sales-invoices";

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
    private UUID branch;
    private UUID warehouse;
    private UUID baseUom;
    private UUID product;
    private UUID customer;
    private UUID cogsAccount;
    private UUID inventoryAccount;
    private UUID arAccount;
    private UUID revenueAccount;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Dairy Co') RETURNING id
                """, UUID.class, unique("SI"));
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));

        branch = jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, 'HQ')
                RETURNING id
                """, UUID.class, organization, unique("BR"));

        warehouse = jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name) VALUES (?, ?, 'Main')
                RETURNING id
                """, UUID.class, organization, unique("WH"));

        baseUom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id
                """, UUID.class, unique("L"));

        product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, organization, unique("MILK"), baseUom);

        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, 1000, 50.0000)
                """, warehouse, product);

        customer = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop A')
                RETURNING id
                """, UUID.class, organization, unique("CUST"));

        cogsAccount = account("5000", "COGS", "EXPENSE", "DEBIT", "COGS");
        inventoryAccount = account("1300", "Inventory", "ASSET", "DEBIT", "INVENTORY");
        arAccount = account("1100", "Accounts Receivable", "ASSET", "DEBIT", "AR_CONTROL");
        revenueAccount = account("4000", "Sales Revenue", "INCOME", "CREDIT", "SALES_REVENUE");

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

    private JsonNode createAndConfirmOrder(String quantity, String unitPrice) throws Exception {
        MvcResult created = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":%s,"unitPrice":%s}]}
                """.formatted(organization, branch, warehouse, customer, product, baseUom,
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

    private JsonNode deliver(UUID orderId, UUID orderLineId, String quantity) throws Exception {
        MvcResult result = postJson(DELIVERIES, key(), """
                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z","memo":"t",
                 "lines":[{"salesOrderLineId":"%s","quantity":%s}]}
                """.formatted(orderId, orderLineId, quantity));
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result);
    }

    private MvcResult invoice(UUID deliveryLineId, String quantity, String unitPrice) throws Exception {
        return postJson(SALES_INVOICES, key(), """
                {"organizationId":"%s","branchId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-23T09:00:00Z","memo":"t",
                 "lines":[{"deliveryLineId":"%s","quantity":%s,"unitPrice":%s}]}
                """.formatted(organization, branch, customer, deliveryLineId, quantity, unitPrice));
    }

    @Test
    @DisplayName("order -> confirm -> deliver -> invoice: Dr AR/Cr Sales Revenue posts for the "
            + "billed amount, trial balance stays zero")
    void goldenPathOrderToInvoice() throws Exception {
        JsonNode order = createAndConfirmOrder("10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());

        JsonNode delivery = deliver(orderId, lineId, "10");
        UUID deliveryLineId = UUID.fromString(delivery.get("lines").get(0).get("id").stringValue());

        MvcResult invoiceResult = invoice(deliveryLineId, "10", "70.0000");
        assertThat(invoiceResult.getResponse().getStatus()).isEqualTo(201);
        JsonNode invoiceBody = body(invoiceResult);
        assertThat(invoiceBody.get("lines").get(0).get("quantity").decimalValue())
                .isEqualByComparingTo("10");
        assertThat(invoiceBody.get("paymentStatus").stringValue()).isEqualTo("UNPAID");
        assertThat(invoiceBody.get("amountOutstanding").decimalValue()).isEqualByComparingTo("700.0000");

        assertThat(ledger.accountBalance(arAccount, null)).isEqualByComparingTo("700.0000");
        assertThat(ledger.accountBalance(revenueAccount, null)).isEqualByComparingTo("-700.0000");
        // Delivery's own COGS/Inventory posting is untouched by invoicing — independent postings.
        assertThat(ledger.accountBalance(cogsAccount, null)).isEqualByComparingTo("500.0000");
        assertThat(ledger.accountBalance(inventoryAccount, null)).isEqualByComparingTo("-500.0000");

        assertThat(ledger.trialBalance(organization, null, null).stream()
                        .map(row -> row.net()).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("invoicing more than a delivery line's unbilled quantity is refused, nothing written")
    void invoiceExceedingDeliveryRejected() throws Exception {
        JsonNode order = createAndConfirmOrder("10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());

        JsonNode delivery = deliver(orderId, lineId, "10");
        UUID deliveryLineId = UUID.fromString(delivery.get("lines").get(0).get("id").stringValue());

        MvcResult result = invoice(deliveryLineId, "11", "70.0000");
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(result).get("code").stringValue()).isEqualTo("SALES.INVOICE_EXCEEDS_DELIVERY");

        assertThat(jdbc.queryForObject(
                "select count(*) from sales.sales_invoice where organization_id = ?",
                Integer.class, organization)).isEqualTo(0);
        assertThat(ledger.accountBalance(arAccount, null)).isEqualByComparingTo("0.0000");
    }

    @Test
    @DisplayName("a delivery with no invoiced line can be reversed: stock and COGS/Inventory unwind, "
            + "the order's delivered quantity is given back")
    void reverseUninvoicedDelivery() throws Exception {
        JsonNode order = createAndConfirmOrder("10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());

        JsonNode delivery = deliver(orderId, lineId, "10");
        UUID deliveryId = UUID.fromString(delivery.get("id").stringValue());

        MvcResult reversal = perform(post(DELIVERIES + "/" + deliveryId + "/reverse")
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"occurredAt":"2026-09-22T16:00:00Z"}
                                """))
                .andReturn();
        assertThat(reversal.getResponse().getStatus()).isEqualTo(201);

        assertThat(ledger.accountBalance(cogsAccount, null)).isEqualByComparingTo("0.0000");
        assertThat(ledger.accountBalance(inventoryAccount, null)).isEqualByComparingTo("0.0000");
        assertThat(jdbc.queryForObject(
                "select quantity_on_hand from inventory.stock_balance where warehouse_id = ? and product_id = ?",
                BigDecimal.class, warehouse, product)).isEqualByComparingTo("1000");

        JsonNode afterReversal = body(perform(get(SALES_ORDERS + "/" + orderId)).andReturn());
        assertThat(afterReversal.get("status").stringValue()).isEqualTo("CONFIRMED");
        assertThat(afterReversal.get("lines").get(0).get("deliveredQuantity").decimalValue())
                .isEqualByComparingTo("0");

        MvcResult secondReversal = perform(post(DELIVERIES + "/" + deliveryId + "/reverse")
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"occurredAt":"2026-09-22T16:00:00Z"}
                                """))
                .andReturn();
        assertThat(secondReversal.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(secondReversal).get("code").stringValue())
                .isEqualTo("SALES.DELIVERY_ALREADY_REVERSED");
    }

    @Test
    @DisplayName("a delivery with an invoiced line cannot be reversed")
    void reverseInvoicedDeliveryRejected() throws Exception {
        JsonNode order = createAndConfirmOrder("10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());

        JsonNode delivery = deliver(orderId, lineId, "10");
        UUID deliveryId = UUID.fromString(delivery.get("id").stringValue());
        UUID deliveryLineId = UUID.fromString(delivery.get("lines").get(0).get("id").stringValue());

        MvcResult invoiceResult = invoice(deliveryLineId, "4", "70.0000");
        assertThat(invoiceResult.getResponse().getStatus()).isEqualTo(201);

        MvcResult reversal = perform(post(DELIVERIES + "/" + deliveryId + "/reverse")
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"occurredAt":"2026-09-22T16:00:00Z"}
                                """))
                .andReturn();
        assertThat(reversal.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(reversal).get("code").stringValue()).isEqualTo("SALES.DELIVERY_ALREADY_INVOICED");

        // Nothing rolled back: the original delivery's own postings and stock are untouched.
        assertThat(ledger.accountBalance(cogsAccount, null)).isEqualByComparingTo("500.0000");
        assertThat(jdbc.queryForObject(
                "select quantity_on_hand from inventory.stock_balance where warehouse_id = ? and product_id = ?",
                BigDecimal.class, warehouse, product)).isEqualByComparingTo("990");
    }

    @Test
    @DisplayName("redelivering after a reversal succeeds — the reversal re-reserves what it gave back, "
            + "instead of the next delivery 500ing on an uncovered reservation")
    void redeliverAfterReversalSucceeds() throws Exception {
        JsonNode order = createAndConfirmOrder("10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());

        JsonNode firstDelivery = deliver(orderId, lineId, "10");
        UUID firstDeliveryId = UUID.fromString(firstDelivery.get("id").stringValue());

        MvcResult reversal = perform(post(DELIVERIES + "/" + firstDeliveryId + "/reverse")
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"occurredAt":"2026-09-22T16:00:00Z"}
                                """))
                .andReturn();
        assertThat(reversal.getResponse().getStatus()).isEqualTo(201);
        assertThat(jdbc.queryForObject(
                "select quantity_reserved from inventory.stock_balance where warehouse_id = ? and product_id = ?",
                BigDecimal.class, warehouse, product)).isEqualByComparingTo("10");

        JsonNode secondDelivery = deliver(orderId, lineId, "10");
        assertThat(secondDelivery.get("lines").get(0).get("quantity").decimalValue())
                .isEqualByComparingTo("10");

        JsonNode afterRedelivery = body(perform(get(SALES_ORDERS + "/" + orderId)).andReturn());
        assertThat(afterRedelivery.get("status").stringValue()).isEqualTo("DELIVERED");
    }

    @Test
    @DisplayName("reversing a partial delivery, then redelivering the order line's full remaining "
            + "quantity in one request, succeeds — module-auditor, second pass, live: the previous "
            + "skip-if-already-ACTIVE logic left a genuine partial leftover hold untouched instead of "
            + "recomputing the line's full remaining capacity, so the line could never be completed "
            + "by any path")
    void reverseThenRedeliverFullRemainingAfterPartialDeliverySucceeds() throws Exception {
        JsonNode order = createAndConfirmOrder("10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());

        JsonNode firstDelivery = deliver(orderId, lineId, "4");
        UUID firstDeliveryId = UUID.fromString(firstDelivery.get("id").stringValue());

        MvcResult reversal = perform(post(DELIVERIES + "/" + firstDeliveryId + "/reverse")
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"occurredAt":"2026-09-22T16:00:00Z"}
                                """))
                .andReturn();
        assertThat(reversal.getResponse().getStatus()).isEqualTo(201);

        JsonNode secondDelivery = deliver(orderId, lineId, "10");
        assertThat(secondDelivery.get("lines").get(0).get("quantity").decimalValue())
                .isEqualByComparingTo("10");

        JsonNode afterRedelivery = body(perform(get(SALES_ORDERS + "/" + orderId)).andReturn());
        assertThat(afterRedelivery.get("status").stringValue()).isEqualTo("DELIVERED");
    }

    @Test
    @DisplayName("reversing a delivery that is itself a reversal mirror is refused with "
            + "CANNOT_REVERSE_A_REVERSAL, not a raw constraint violation — module-auditor, second "
            + "pass, live: order.recordReversal used to run before Delivery.reverse()'s own guard, "
            + "hitting sales_order_line_delivered_not_negative first and surfacing as "
            + "COMMON.VALIDATION_FAILED")
    void reversingAReversalMirrorIsRefused() throws Exception {
        JsonNode order = createAndConfirmOrder("10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());

        JsonNode delivery = deliver(orderId, lineId, "10");
        UUID deliveryId = UUID.fromString(delivery.get("id").stringValue());

        MvcResult reversal = perform(post(DELIVERIES + "/" + deliveryId + "/reverse")
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"occurredAt":"2026-09-22T16:00:00Z"}
                                """))
                .andReturn();
        assertThat(reversal.getResponse().getStatus()).isEqualTo(201);
        UUID mirrorId = UUID.fromString(body(reversal).get("id").stringValue());

        MvcResult secondReversal = perform(post(DELIVERIES + "/" + mirrorId + "/reverse")
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"occurredAt":"2026-09-22T17:00:00Z"}
                                """))
                .andReturn();
        assertThat(secondReversal.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(secondReversal).get("code").stringValue())
                .isEqualTo("SALES.CANNOT_REVERSE_A_REVERSAL");
    }

    @Test
    @DisplayName("reversing a delivery whose original FEFO reservation split across two batches "
            + "succeeds — module-auditor, second pass, live: the previous per-mirror-line loop "
            + "re-checked a stale snapshot and tried to reserve the same order line twice, and the "
            + "second call always hit RESERVATION_ALREADY_HELD against the first call's own "
            + "just-committed reservation, which (unprotected by REQUIRES_NEW) turned into a 500 "
            + "that undid the whole reversal")
    void reversingAFefoSplitDeliverySucceeds() throws Exception {
        UUID batchProduct = jdbc.queryForObject("""
                INSERT INTO catalog.product
                    (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days)
                VALUES (?, ?, 'Batch Milk', ?, true, 90) RETURNING id
                """, UUID.class, organization, unique("BMILK"), baseUom);
        UUID batch1 = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, manufactured_on, expires_on, status)
                VALUES (?, ?, CURRENT_DATE - 5, CURRENT_DATE + 10, 'ACTIVE') RETURNING id
                """, UUID.class, batchProduct, unique("LOT1"));
        UUID batch2 = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, manufactured_on, expires_on, status)
                VALUES (?, ?, CURRENT_DATE - 1, CURRENT_DATE + 30, 'ACTIVE') RETURNING id
                """, UUID.class, batchProduct, unique("LOT2"));
        jdbc.update("""
                INSERT INTO inventory.stock_balance
                    (warehouse_id, product_id, batch_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, ?, 5, 50.0000)
                """, warehouse, batchProduct, batch1);
        jdbc.update("""
                INSERT INTO inventory.stock_balance
                    (warehouse_id, product_id, batch_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, ?, 20, 50.0000)
                """, warehouse, batchProduct, batch2);

        MvcResult created = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":8,"unitPrice":70.0000}]}
                """.formatted(organization, branch, warehouse, customer, batchProduct, baseUom));
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        UUID orderId = UUID.fromString(body(created).get("id").stringValue());
        MvcResult confirmed = perform(post(SALES_ORDERS + "/" + orderId + "/confirm")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(confirmed.getResponse().getStatus()).isEqualTo(200);
        UUID lineId = UUID.fromString(body(confirmed).get("lines").get(0).get("id").stringValue());

        // FEFO draws batch1's 5 (earlier expiry) first, then 3 from batch2 — two mirror lines on reversal.
        JsonNode delivery = deliver(orderId, lineId, "8");
        assertThat(delivery.get("lines").size()).isEqualTo(2);
        UUID deliveryId = UUID.fromString(delivery.get("id").stringValue());

        MvcResult reversal = perform(post(DELIVERIES + "/" + deliveryId + "/reverse")
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"occurredAt":"2026-09-22T16:00:00Z"}
                                """))
                .andReturn();
        assertThat(reversal.getResponse().getStatus()).isEqualTo(201);

        BigDecimal totalReserved = jdbc.queryForObject("""
                select coalesce(sum(quantity_reserved), 0) from inventory.stock_balance
                where warehouse_id = ? and product_id = ?
                """, BigDecimal.class, warehouse, batchProduct);
        assertThat(totalReserved).isEqualByComparingTo("8");
    }

    @Test
    @DisplayName("reversing a delivery whose only batch has since been blocked still succeeds — the "
            + "reversal itself must never fail just because re-reserving can't be — module-auditor, "
            + "second pass, live: reserve() throwing BATCH_NOT_ACTIVE inside the old unprotected "
            + "try/catch marked the shared transaction rollback-only, turning a legitimate reversal "
            + "into a 500 that undid it entirely")
    void reversingADeliveryWhoseBatchWasSubsequentlyBlockedSucceeds() throws Exception {
        UUID batchProduct = jdbc.queryForObject("""
                INSERT INTO catalog.product
                    (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days)
                VALUES (?, ?, 'Recalled Milk', ?, true, 90) RETURNING id
                """, UUID.class, organization, unique("RMILK"), baseUom);
        UUID batch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, manufactured_on, expires_on, status)
                VALUES (?, ?, CURRENT_DATE - 5, CURRENT_DATE + 10, 'ACTIVE') RETURNING id
                """, UUID.class, batchProduct, unique("LOT3"));
        jdbc.update("""
                INSERT INTO inventory.stock_balance
                    (warehouse_id, product_id, batch_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, ?, 10, 50.0000)
                """, warehouse, batchProduct, batch);

        MvcResult created = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":6,"unitPrice":70.0000}]}
                """.formatted(organization, branch, warehouse, customer, batchProduct, baseUom));
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        UUID orderId = UUID.fromString(body(created).get("id").stringValue());
        MvcResult confirmed = perform(post(SALES_ORDERS + "/" + orderId + "/confirm")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(confirmed.getResponse().getStatus()).isEqualTo(200);
        UUID lineId = UUID.fromString(body(confirmed).get("lines").get(0).get("id").stringValue());

        JsonNode delivery = deliver(orderId, lineId, "6");
        UUID deliveryId = UUID.fromString(delivery.get("id").stringValue());

        jdbc.update("update inventory.batch set status = 'BLOCKED' where id = ?", batch);

        MvcResult reversal = perform(post(DELIVERIES + "/" + deliveryId + "/reverse")
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"occurredAt":"2026-09-22T16:00:00Z"}
                                """))
                .andReturn();
        assertThat(reversal.getResponse().getStatus()).isEqualTo(201);

        assertThat(jdbc.queryForObject("""
                select quantity_on_hand from inventory.stock_balance
                where warehouse_id = ? and product_id = ? and batch_id = ?
                """, BigDecimal.class, warehouse, batchProduct, batch)).isEqualByComparingTo("10");
        // The only batch that ever held this stock is now blocked — re-reservation legitimately
        // cannot succeed. No ACTIVE reservation exists for the line; the next delivery attempt
        // against it gets a clean DELIVERY_RESERVATION_INSUFFICIENT 409, not a silent false cover.
        assertThat(jdbc.queryForObject("""
                select count(*) from inventory.stock_reservation
                where source_doc_type = 'SALES_ORDER' and source_doc_line_id = ? and status = 'ACTIVE'
                """, Integer.class, lineId)).isEqualTo(0);

        MvcResult secondDeliveryAttempt = postJson(DELIVERIES, key(), """
                {"salesOrderId":"%s","occurredAt":"2026-09-22T17:00:00Z",
                 "lines":[{"salesOrderLineId":"%s","quantity":6}]}
                """.formatted(orderId, lineId));
        assertThat(secondDeliveryAttempt.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(secondDeliveryAttempt).get("code").stringValue())
                .isEqualTo("SALES.DELIVERY_RESERVATION_INSUFFICIENT");
    }

    @Test
    @DisplayName("the credit limit counts a fully delivered but not yet invoiced order at its full "
            + "value — module-auditor, second pass, live: the previous ordered-minus-delivered "
            + "formula, and a status list that stopped at PARTIALLY_DELIVERED, both went to zero "
            + "the moment an order finished delivering, so a customer could hold unlimited "
            + "delivered-but-unbilled goods against any credit limit")
    void creditLimitCountsDeliveredButUninvoicedOrders() throws Exception {
        jdbc.update("update customer.customer set credit_limit = 1000 where id = ?", customer);

        JsonNode first = createAndConfirmOrder("10", "70.0000"); // 700
        UUID firstOrderId = UUID.fromString(first.get("id").stringValue());
        UUID firstLineId = UUID.fromString(first.get("lines").get(0).get("id").stringValue());
        deliver(firstOrderId, firstLineId, "10"); // fully delivered, never invoiced — still 700 owed

        JsonNode firstReread = body(perform(get(SALES_ORDERS + "/" + firstOrderId)).andReturn());
        assertThat(firstReread.get("status").stringValue()).isEqualTo("DELIVERED");

        MvcResult secondCreated = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":10,"unitPrice":70.0000}]}
                """.formatted(organization, branch, warehouse, customer, product, baseUom));
        assertThat(secondCreated.getResponse().getStatus()).isEqualTo(201);
        UUID secondOrderId = UUID.fromString(body(secondCreated).get("id").stringValue());

        // 700 (first, delivered-but-uninvoiced) + 700 (this order) = 1400 > 1000 limit.
        MvcResult secondConfirm = perform(post(SALES_ORDERS + "/" + secondOrderId + "/confirm")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(secondConfirm.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(secondConfirm).get("code").stringValue()).isEqualTo("SALES.CREDIT_LIMIT_EXCEEDED");
    }

    @Test
    @DisplayName("a caller with no SALES.READ grant in this organization is refused before any "
            + "branch, customer or delivery line id it supplied is validated or revealed — "
            + "module-auditor: the previous ordering let an unauthorized caller fingerprint real "
            + "ids in another organization via which of three different error codes came back")
    void recordingWithNoReadPermissionIsRefusedBeforeAnyValidation() throws Exception {
        UUID otherOrganization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Other Co') RETURNING id
                """, UUID.class, unique("OTH"));
        UUID outsiderAccount = TestIdentities.account(jdbc, "outsider", otherOrganization);
        UUID outsiderRole = TestIdentities.role(jdbc, "OUT", "Outsider", otherOrganization, "SALES.SELL");
        TestIdentities.assign(jdbc, outsiderAccount, outsiderRole, "ORGANIZATION", otherOrganization);
        String outsiderBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, outsiderAccount);

        // Every id below is fake — a caller with real SALES.READ would get a clean 404 on the
        // branch or customer; this caller must be refused before any of that is even checked.
        MvcResult result = mvc.perform(post(SALES_INVOICES)
                        .header(HttpHeaders.AUTHORIZATION, outsiderBearer)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","branchId":"%s","customerId":"%s",
                                 "occurredAt":"2026-09-23T09:00:00Z",
                                 "lines":[{"deliveryLineId":"%s","quantity":5,"unitPrice":70.0000}]}
                                """.formatted(organization, UUID.randomUUID(), UUID.randomUUID(),
                                UUID.randomUUID())))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(body(result).get("code").stringValue()).isEqualTo("COMMON.FORBIDDEN");
    }

    @Test
    @DisplayName("CRITICAL: a delivery line whose delivery was reversed can no longer be invoiced — "
            + "AR and revenue must never post for goods that came back")
    void reversedDeliveryCannotBeInvoiced() throws Exception {
        JsonNode order = createAndConfirmOrder("10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());

        JsonNode delivery = deliver(orderId, lineId, "10");
        UUID deliveryId = UUID.fromString(delivery.get("id").stringValue());
        UUID deliveryLineId = UUID.fromString(delivery.get("lines").get(0).get("id").stringValue());
        UUID reversalMirrorLineId;

        MvcResult reversal = perform(post(DELIVERIES + "/" + deliveryId + "/reverse")
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"occurredAt":"2026-09-22T16:00:00Z"}
                                """))
                .andReturn();
        assertThat(reversal.getResponse().getStatus()).isEqualTo(201);
        reversalMirrorLineId = UUID.fromString(body(reversal).get("lines").get(0).get("id").stringValue());
        assertThat(jdbc.queryForObject(
                "select quantity_on_hand from inventory.stock_balance where warehouse_id = ? and product_id = ?",
                BigDecimal.class, warehouse, product)).isEqualByComparingTo("1000");

        MvcResult invoiceOriginal = invoice(deliveryLineId, "10", "70.0000");
        assertThat(invoiceOriginal.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(invoiceOriginal).get("code").stringValue())
                .isEqualTo("SALES.DELIVERY_LINE_NOT_INVOICEABLE");

        MvcResult invoiceMirror = invoice(reversalMirrorLineId, "10", "70.0000");
        assertThat(invoiceMirror.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(invoiceMirror).get("code").stringValue())
                .isEqualTo("SALES.DELIVERY_LINE_NOT_INVOICEABLE");

        assertThat(jdbc.queryForObject("select count(*) from sales.sales_invoice where organization_id = ?",
                Integer.class, organization)).isEqualTo(0);
        assertThat(ledger.accountBalance(arAccount, null)).isEqualByComparingTo("0.0000");
        assertThat(ledger.accountBalance(revenueAccount, null)).isEqualByComparingTo("0.0000");
    }

    @Test
    @DisplayName("invoicing against a delivery line id that doesn't exist is refused")
    void invoiceAgainstUnknownDeliveryLineRejected() throws Exception {
        MvcResult result = invoice(UUID.randomUUID(), "5", "70.0000");
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(result).get("code").stringValue()).isEqualTo("SALES.DELIVERY_LINE_NOT_FOUND");
    }

    @Test
    @DisplayName("cancelling a partially delivered order is refused — correct it with a reversal instead")
    void cancelPartiallyDeliveredOrderRejected() throws Exception {
        JsonNode order = createAndConfirmOrder("10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
        deliver(orderId, lineId, "4");

        MvcResult result = perform(post(SALES_ORDERS + "/" + orderId + "/cancel")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(result).get("code").stringValue())
                .isEqualTo("SALES.CANNOT_CANCEL_PARTIALLY_DELIVERED");

        JsonNode reread = body(perform(get(SALES_ORDERS + "/" + orderId)).andReturn());
        assertThat(reread.get("status").stringValue()).isEqualTo("PARTIALLY_DELIVERED");
    }

    @Test
    @DisplayName("closing an order with nothing delivered yet is refused — cancel it instead")
    void closeOrderWithNothingDeliveredRejected() throws Exception {
        JsonNode order = createAndConfirmOrder("10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());

        MvcResult result = perform(post(SALES_ORDERS + "/" + orderId + "/close")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(result).get("code").stringValue())
                .isEqualTo("SALES.CANNOT_CLOSE_NOTHING_DELIVERED");
    }

    @Test
    @DisplayName("closing an already-closed order is refused")
    void closeAlreadyClosedOrderRejected() throws Exception {
        JsonNode order = createAndConfirmOrder("10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
        deliver(orderId, lineId, "4");

        MvcResult firstClose = perform(post(SALES_ORDERS + "/" + orderId + "/close")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(firstClose.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(firstClose).get("status").stringValue()).isEqualTo("CLOSED");

        MvcResult secondClose = perform(post(SALES_ORDERS + "/" + orderId + "/close")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(secondClose.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(secondClose).get("code").stringValue())
                .isEqualTo("SALES.SALES_ORDER_ALREADY_CLOSED");
    }

    @Test
    @DisplayName("reversing a delivery on a CLOSED order gives back no reservation — a CLOSED order "
            + "can never be delivered against again, so re-reserving would just block real stock with "
            + "nothing that could ever consume it — module-auditor, third pass, live: recomputeStatus "
            + "never moves a CLOSED order back out of that status, so the old re-reserve logic (which "
            + "only looked at ordered-minus-delivered quantity) reserved the gap anyway")
    void reversingADeliveryOnAClosedOrderDoesNotReReserve() throws Exception {
        JsonNode order = createAndConfirmOrder("10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());

        JsonNode delivery = deliver(orderId, lineId, "4");
        UUID deliveryId = UUID.fromString(delivery.get("id").stringValue());

        MvcResult closed = perform(post(SALES_ORDERS + "/" + orderId + "/close")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(closed.getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("""
                select count(*) from inventory.stock_reservation
                where source_doc_type = 'SALES_ORDER' and source_doc_id = ? and status = 'ACTIVE'
                """, Integer.class, orderId)).isEqualTo(0);

        MvcResult reversal = perform(post(DELIVERIES + "/" + deliveryId + "/reverse")
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"occurredAt":"2026-09-22T16:00:00Z"}
                                """))
                .andReturn();
        assertThat(reversal.getResponse().getStatus()).isEqualTo(201);

        JsonNode reread = body(perform(get(SALES_ORDERS + "/" + orderId)).andReturn());
        assertThat(reread.get("status").stringValue()).isEqualTo("CLOSED");
        assertThat(jdbc.queryForObject("""
                select count(*) from inventory.stock_reservation
                where source_doc_type = 'SALES_ORDER' and source_doc_id = ? and status = 'ACTIVE'
                """, Integer.class, orderId)).isEqualTo(0);
    }

    @Test
    @DisplayName("reversing a delivery of stock expiring within the reservation hold succeeds, and "
            + "the freed stock is genuinely re-reserved — module-auditor/definition-of-done-auditor, "
            + "third pass, live: the previous pre-check (availableAcrossBatches) ignored shelf life "
            + "entirely, so a routine reversal of ordinary, not-even-close-to-expiry stock could pass "
            + "the pre-check and then watch reserve() throw INSUFFICIENT_STOCK anyway, refusing the "
            + "whole reversal — not a narrow edge case, routine for any product reversed within a few "
            + "days of its own shelf life")
    void reversingShortShelfLifeStockSucceedsAndReReserves() throws Exception {
        UUID batchProduct = jdbc.queryForObject("""
                INSERT INTO catalog.product
                    (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days)
                VALUES (?, ?, 'Short Life Milk', ?, true, 14) RETURNING id
                """, UUID.class, organization, unique("SLMILK"), baseUom);
        UUID batch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, manufactured_on, expires_on, status)
                VALUES (?, ?, CURRENT_DATE - 8, CURRENT_DATE + 6, 'ACTIVE') RETURNING id
                """, UUID.class, batchProduct, unique("LOT4"));
        jdbc.update("""
                INSERT INTO inventory.stock_balance
                    (warehouse_id, product_id, batch_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, ?, 10, 50.0000)
                """, warehouse, batchProduct, batch);

        MvcResult created = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":6,"unitPrice":70.0000}]}
                """.formatted(organization, branch, warehouse, customer, batchProduct, baseUom));
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        UUID orderId = UUID.fromString(body(created).get("id").stringValue());
        MvcResult confirmed = perform(post(SALES_ORDERS + "/" + orderId + "/confirm")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(confirmed.getResponse().getStatus())
                .as(confirmed.getResponse().getContentAsString()).isEqualTo(200);
        UUID lineId = UUID.fromString(body(confirmed).get("lines").get(0).get("id").stringValue());

        JsonNode delivery = deliver(orderId, lineId, "6");
        UUID deliveryId = UUID.fromString(delivery.get("id").stringValue());

        // The batch has 6 days left — inside the module's own (now 3-day) reservation hold, so the
        // old pre-check's shelf-life blindness would not even have been the failure mode here; this
        // proves the everyday case (a batch nowhere near "already gone") is never refused either.
        MvcResult reversal = perform(post(DELIVERIES + "/" + deliveryId + "/reverse")
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"occurredAt":"2026-09-22T16:00:00Z"}
                                """))
                .andReturn();
        assertThat(reversal.getResponse().getStatus())
                .as(reversal.getResponse().getContentAsString()).isEqualTo(201);

        assertThat(jdbc.queryForObject("""
                select count(*) from inventory.stock_reservation
                where source_doc_type = 'SALES_ORDER' and source_doc_line_id = ? and status = 'ACTIVE'
                """, Integer.class, lineId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select coalesce(sum(quantity - quantity_consumed), 0) from inventory.stock_reservation
                where source_doc_type = 'SALES_ORDER' and source_doc_line_id = ? and status = 'ACTIVE'
                """, BigDecimal.class, lineId)).isEqualByComparingTo("6");
    }

    @Test
    @DisplayName("reversing a delivery whose only batch expires inside the 3-day reservation hold "
            + "still succeeds; re-reservation is correctly skipped, not silently over-covered — "
            + "module-auditor, fifth pass, live: the sibling test above uses a batch expiring at "
            + "+6 days, which was always inside the 3-day hold regardless of whether the pre-check "
            + "applied the shelf-life floor at all, so it could not actually distinguish the fixed "
            + "pre-check from the original floor-blind one (mutation-proven: reverting to "
            + "availableAcrossBatches left every sales test, including that one, green)")
    void reversingBatchExpiringInsideTheHoldSkipsReReservation() throws Exception {
        UUID batchProduct = jdbc.queryForObject("""
                INSERT INTO catalog.product
                    (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days)
                VALUES (?, ?, 'About To Expire Milk', ?, true, 14) RETURNING id
                """, UUID.class, organization, unique("ATEMILK"), baseUom);
        // Expires comfortably outside the 3-day floor at confirm time — reserve() must be able to
        // hold it in the first place before there is anything to reverse.
        UUID batch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, manufactured_on, expires_on, status)
                VALUES (?, ?, CURRENT_DATE - 5, CURRENT_DATE + 10, 'ACTIVE') RETURNING id
                """, UUID.class, batchProduct, unique("LOT5"));
        jdbc.update("""
                INSERT INTO inventory.stock_balance
                    (warehouse_id, product_id, batch_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, ?, 10, 50.0000)
                """, warehouse, batchProduct, batch);

        MvcResult created = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":6,"unitPrice":70.0000}]}
                """.formatted(organization, branch, warehouse, customer, batchProduct, baseUom));
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        UUID orderId = UUID.fromString(body(created).get("id").stringValue());
        MvcResult confirmed = perform(post(SALES_ORDERS + "/" + orderId + "/confirm")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(confirmed.getResponse().getStatus())
                .as(confirmed.getResponse().getContentAsString()).isEqualTo(200);
        UUID lineId = UUID.fromString(body(confirmed).get("lines").get(0).get("id").stringValue());

        JsonNode delivery = deliver(orderId, lineId, "6");
        UUID deliveryId = UUID.fromString(delivery.get("id").stringValue());

        // Ages the batch to expire tomorrow — inside the 3-day RESERVATION_HOLD floor — between the
        // delivery and its reversal, the same "something changed in the meantime" shape as the
        // sibling blocked-batch test. reserve()'s own FEFO pass would refuse to hold a batch this
        // close to expiry (it could expire mid-hold), and the fixed pre-check now agrees with that
        // ahead of time instead of finding out the hard way.
        jdbc.update("update inventory.batch set expires_on = CURRENT_DATE + 1 where id = ?", batch);

        MvcResult reversal = perform(post(DELIVERIES + "/" + deliveryId + "/reverse")
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"occurredAt":"2026-09-22T16:00:00Z"}
                                """))
                .andReturn();
        assertThat(reversal.getResponse().getStatus())
                .as(reversal.getResponse().getContentAsString()).isEqualTo(201);

        assertThat(jdbc.queryForObject("""
                select quantity_on_hand from inventory.stock_balance
                where warehouse_id = ? and product_id = ? and batch_id = ?
                """, BigDecimal.class, warehouse, batchProduct, batch)).isEqualByComparingTo("10");
        assertThat(jdbc.queryForObject("""
                select count(*) from inventory.stock_reservation
                where source_doc_type = 'SALES_ORDER' and source_doc_line_id = ? and status = 'ACTIVE'
                """, Integer.class, lineId)).isEqualTo(0);
    }

    @Test
    @DisplayName("reversing a delivery drawn from two batches, where only one ages into the "
            + "reservation hold before the reversal, re-reserves exactly what the surviving batch "
            + "can cover — not zero, and not the full original quantity — round 6, P5.3: round 5's "
            + "own fix (reReserveGivenBackCapacity reserving min(available, remaining) instead of "
            + "skipping entirely on any shortfall) had no test proving the PARTIAL case; the "
            + "sibling test above only proves the all-or-nothing (0) case")
    void reversingWithOneBatchAgedOutOfTwoReReservesOnlyWhatSurvives() throws Exception {
        UUID batchProduct = jdbc.queryForObject("""
                INSERT INTO catalog.product
                    (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days)
                VALUES (?, ?, 'Two Batch Milk', ?, true, 14) RETURNING id
                """, UUID.class, organization, unique("TBMILK"), baseUom);
        // farBatch always stays outside the 3-day hold floor; nearBatch starts outside it too (so
        // reserve() can hold both at confirm time) but is aged inside it before the reversal —
        // FEFO draws nearBatch first (5) then farBatch (3) for the order's 8 units.
        UUID nearBatch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, manufactured_on, expires_on, status)
                VALUES (?, ?, CURRENT_DATE - 3, CURRENT_DATE + 7, 'ACTIVE') RETURNING id
                """, UUID.class, batchProduct, unique("NEAR"));
        UUID farBatch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, manufactured_on, expires_on, status)
                VALUES (?, ?, CURRENT_DATE - 5, CURRENT_DATE + 10, 'ACTIVE') RETURNING id
                """, UUID.class, batchProduct, unique("FAR"));
        jdbc.update("""
                INSERT INTO inventory.stock_balance
                    (warehouse_id, product_id, batch_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, ?, 5, 50.0000)
                """, warehouse, batchProduct, nearBatch);
        jdbc.update("""
                INSERT INTO inventory.stock_balance
                    (warehouse_id, product_id, batch_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, ?, 3, 50.0000)
                """, warehouse, batchProduct, farBatch);

        MvcResult created = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":8,"unitPrice":70.0000}]}
                """.formatted(organization, branch, warehouse, customer, batchProduct, baseUom));
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        UUID orderId = UUID.fromString(body(created).get("id").stringValue());
        MvcResult confirmed = perform(post(SALES_ORDERS + "/" + orderId + "/confirm")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(confirmed.getResponse().getStatus())
                .as(confirmed.getResponse().getContentAsString()).isEqualTo(200);
        UUID lineId = UUID.fromString(body(confirmed).get("lines").get(0).get("id").stringValue());

        JsonNode delivery = deliver(orderId, lineId, "8");
        UUID deliveryId = UUID.fromString(delivery.get("id").stringValue());

        // Only nearBatch ages inside the hold floor; farBatch's 3 units remain genuinely available.
        jdbc.update("update inventory.batch set expires_on = CURRENT_DATE + 1 where id = ?", nearBatch);

        MvcResult reversal = perform(post(DELIVERIES + "/" + deliveryId + "/reverse")
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"occurredAt":"2026-09-22T16:00:00Z"}
                                """))
                .andReturn();
        assertThat(reversal.getResponse().getStatus())
                .as(reversal.getResponse().getContentAsString()).isEqualTo(201);

        // Exactly the farBatch's 3 units re-reserved — not 0 (it was genuinely available), and not
        // 8 (the full original quantity, which nothing on hand could actually cover anymore).
        assertThat(jdbc.queryForObject("""
                select coalesce(sum(quantity - quantity_consumed), 0) from inventory.stock_reservation
                where source_doc_type = 'SALES_ORDER' and source_doc_line_id = ? and status = 'ACTIVE'
                """, BigDecimal.class, lineId)).isEqualByComparingTo("3");
        assertThat(jdbc.queryForObject("""
                select count(*) from inventory.stock_reservation
                where source_doc_type = 'SALES_ORDER' and source_doc_line_id = ? and status = 'ACTIVE'
                  and batch_id = ?
                """, Integer.class, lineId, farBatch)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select count(*) from inventory.stock_reservation
                where source_doc_type = 'SALES_ORDER' and source_doc_line_id = ? and status = 'ACTIVE'
                  and batch_id = ?
                """, Integer.class, lineId, nearBatch)).isEqualTo(0);
    }

    @Test
    @DisplayName("the credit limit counts a CLOSED order's delivered-but-uninvoiced value, priced at "
            + "the order's own unit price even when it hasn't been invoiced at all — "
            + "definition-of-done-auditor, third pass, live: closing an order without invoicing it "
            + "made its delivered value disappear from every other order's credit check")
    void creditLimitCountsClosedOrdersDeliveredValue() throws Exception {
        jdbc.update("update customer.customer set credit_limit = 1000 where id = ?", customer);

        JsonNode orderA = createAndConfirmOrder("10", "100.0000");
        UUID orderAId = UUID.fromString(orderA.get("id").stringValue());
        UUID lineAId = UUID.fromString(orderA.get("lines").get(0).get("id").stringValue());
        deliver(orderAId, lineAId, "9"); // 900 committed at A's own price, never invoiced

        MvcResult closedA = perform(post(SALES_ORDERS + "/" + orderAId + "/close")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(closedA.getResponse().getStatus()).isEqualTo(200);

        // 900 (A, delivered-but-uninvoiced) + 700 (B) = 1600 > 1000 limit.
        MvcResult createdB = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":7,"unitPrice":100.0000}]}
                """.formatted(organization, branch, warehouse, customer, product, baseUom));
        assertThat(createdB.getResponse().getStatus()).isEqualTo(201);
        UUID orderBId = UUID.fromString(body(createdB).get("id").stringValue());

        MvcResult confirmB = perform(post(SALES_ORDERS + "/" + orderBId + "/confirm")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(confirmB.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(confirmB).get("code").stringValue()).isEqualTo("SALES.CREDIT_LIMIT_EXCEEDED");
    }
}
