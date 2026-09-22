package com.oakebase.sales;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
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
        return prefix + (System.nanoTime() % 1000000);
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
}
