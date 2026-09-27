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

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * What {@code sales} leaves behind in the two ledgers, checked from the ledgers themselves:
 * zero-value documents (nothing to post, nothing refused), a closed fiscal period (refused, nothing
 * written), and Test 2 replayed over sales-generated stock movements. Fixtures are raw SQL — stock
 * is seeded as a ledger {@code RECEIPT} with its matching balance, so the replay starts consistent.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("sales ledger integrity")
class SalesLedgerIntegrityIT extends AbstractIntegrationTest {

    private static final String SALES_ORDERS = "/api/v1/sales-orders";
    private static final String QUICK_SALE = "/api/v1/sales-orders/quick-sale";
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

    private String bearer;
    private UUID organization;
    private UUID branch;
    private UUID warehouse;
    private UUID baseUom;
    private UUID product;
    private UUID zeroCostProduct;
    private UUID customer;
    private UUID fiscalPeriod;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Dairy Co') RETURNING id
                """, UUID.class, unique("LI"));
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
        product = product("Milk", "100", "50.0000");
        zeroCostProduct = product("Sample Sachet", "100", "0.0000");
        customer = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop A')
                RETURNING id
                """, UUID.class, organization, unique("CUST"));

        account("5000", "COGS", "EXPENSE", "DEBIT", "COGS");
        account("1300", "Inventory", "ASSET", "DEBIT", "INVENTORY");
        account("1100", "Accounts Receivable", "ASSET", "DEBIT", "AR_CONTROL");
        account("4000", "Sales Revenue", "INCOME", "CREDIT", "SALES_REVENUE");
        account("1010", "Cash", "ASSET", "DEBIT", "CASH");

        UUID fiscalYear = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, '2026-2027', DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, organization);
        fiscalPeriod = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on)
                VALUES (?, 1, DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, fiscalYear);
    }

    /** A product with {@code onHand} units at {@code unitCost}, seeded as a ledger RECEIPT plus its
     *  matching balance so the stock ledger replays to exactly what the balance says. */
    private UUID product(String name, String onHand, String unitCost) {
        UUID id = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, ?, ?) RETURNING id
                """, UUID.class, organization, unique("P"), name, baseUom);
        jdbc.update("""
                INSERT INTO inventory.stock_movement (warehouse_id, product_id, quantity, unit_cost,
                    movement_type, source_doc_type, source_doc_id, occurred_at)
                VALUES (?, ?, ?::numeric, ?::numeric, 'RECEIPT', 'TEST_SEED', uuidv7(), TIMESTAMPTZ '2026-09-01T00:00:00Z')
                """, warehouse, id, onHand, unitCost);
        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, ?::numeric, ?::numeric)
                """, warehouse, id, onHand, unitCost);
        return id;
    }

    private void account(String code, String name, String type, String normal, String role) {
        jdbc.update("""
                INSERT INTO accounting.account
                    (organization_id, code, name, account_type, normal_balance, role)
                VALUES (?, ?, ?, ?, ?, ?)
                """, organization, code, name, type, normal, role);
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private MvcResult postJson(String path, String contentJson) throws Exception {
        MockHttpServletRequestBuilder request = post(path)
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(contentJson);
        return mvc.perform(request).andReturn();
    }

    /** Creates and confirms a one-line order; returns {@code [orderId, orderLineId]}. */
    private UUID[] confirmedOrder(UUID productId, String quantity, String unitPrice) throws Exception {
        MvcResult created = postJson(SALES_ORDERS, """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":%s,"unitPrice":%s}]}
                """.formatted(organization, branch, warehouse, customer, productId, baseUom, quantity, unitPrice));
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        UUID orderId = UUID.fromString(body(created).get("id").stringValue());
        UUID lineId = UUID.fromString(body(created).get("lines").get(0).get("id").stringValue());
        MvcResult confirmed = postJson(SALES_ORDERS + "/" + orderId + "/confirm", "");
        assertThat(confirmed.getResponse().getStatus()).isEqualTo(200);
        return new UUID[] {orderId, lineId};
    }

    private MvcResult deliver(UUID orderId, UUID lineId, String quantity) throws Exception {
        return postJson(DELIVERIES, """
                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"salesOrderLineId":"%s","quantity":%s}]}
                """.formatted(orderId, lineId, quantity));
    }

    private MvcResult reverse(UUID deliveryId) throws Exception {
        return postJson(DELIVERIES + "/" + deliveryId + "/reverse",
                "{\"occurredAt\":\"2026-09-22T16:00:00Z\"}");
    }

    private MvcResult invoice(UUID deliveryLineId, String quantity, String unitPrice) throws Exception {
        return postJson(SALES_INVOICES, """
                {"organizationId":"%s","branchId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-23T09:00:00Z",
                 "lines":[{"deliveryLineId":"%s","quantity":%s,"unitPrice":%s}]}
                """.formatted(organization, branch, customer, deliveryLineId, quantity, unitPrice));
    }

    private int entriesFor(String sourceDocType, UUID sourceDocId) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM accounting.journal_entry
                WHERE source_doc_type = ? AND source_doc_id = ?
                """, Integer.class, sourceDocType, sourceDocId);
    }

    private BigDecimal onHand(UUID productId) {
        return jdbc.queryForObject("""
                SELECT sum(quantity_on_hand) FROM inventory.stock_balance
                WHERE warehouse_id = ? AND product_id = ?
                """, BigDecimal.class, warehouse, productId);
    }

    private BigDecimal trialBalance() {
        return jdbc.queryForObject("""
                SELECT coalesce(sum(l.debit) - sum(l.credit), 0)
                FROM accounting.journal_line l JOIN accounting.journal_entry e ON e.id = l.journal_entry_id
                WHERE e.organization_id = ?
                """, BigDecimal.class, organization);
    }

    // ---------------------------------------------------------------- zero-value documents

    @Test
    @DisplayName("stock at cost 0 delivers and reverses: no COGS entry either way, stock round-trips")
    void zeroCostDeliveryPostsNothingAndReverses() throws Exception {
        UUID[] order = confirmedOrder(zeroCostProduct, "10", "5.0000");

        MvcResult delivered = deliver(order[0], order[1], "10");
        assertThat(delivered.getResponse().getStatus()).isEqualTo(201);
        UUID deliveryId = UUID.fromString(body(delivered).get("id").stringValue());
        assertThat(entriesFor("DELIVERY", deliveryId)).isZero();
        assertThat(onHand(zeroCostProduct)).isEqualByComparingTo("90");

        MvcResult reversed = reverse(deliveryId);
        assertThat(reversed.getResponse().getStatus()).isEqualTo(201);
        assertThat(onHand(zeroCostProduct)).isEqualByComparingTo("100");
        assertThat(trialBalance()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("a free line invoices at 0: no AR entry, reads PAID with nothing outstanding")
    void freeInvoicePostsNothingAndReadsPaid() throws Exception {
        UUID[] order = confirmedOrder(product, "2", "0.0000");
        MvcResult delivered = deliver(order[0], order[1], "2");
        assertThat(delivered.getResponse().getStatus()).isEqualTo(201);
        UUID deliveryLineId = UUID.fromString(body(delivered).get("lines").get(0).get("id").stringValue());

        MvcResult invoiced = invoice(deliveryLineId, "2", "0.0000");

        assertThat(invoiced.getResponse().getStatus()).isEqualTo(201);
        JsonNode invoice = body(invoiced);
        assertThat(invoice.get("paymentStatus").stringValue()).isEqualTo("PAID");
        assertThat(invoice.get("amountOutstanding").decimalValue()).isEqualByComparingTo("0");
        assertThat(entriesFor("SALES_INVOICE", UUID.fromString(invoice.get("id").stringValue()))).isZero();
        // The delivery itself still carried real cost, so COGS did post.
        assertThat(entriesFor("DELIVERY", UUID.fromString(body(delivered).get("id").stringValue()))).isOne();
        assertThat(trialBalance()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("a quick sale of free, zero-cost goods succeeds end to end")
    void quickSaleOfFreeZeroCostGoods() throws Exception {
        MvcResult result = postJson(QUICK_SALE, """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":3,"unitPrice":0}]}
                """.formatted(organization, branch, warehouse, customer, zeroCostProduct, baseUom));

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(result).get("invoice").get("paymentStatus").stringValue()).isEqualTo("PAID");
        assertThat(onHand(zeroCostProduct)).isEqualByComparingTo("97");
    }

    // ---------------------------------------------------------------- closed period (Test 8)

    private void closePeriod() {
        jdbc.update("UPDATE accounting.fiscal_period SET status = 'CLOSED', closed_at = now() WHERE id = ?",
                fiscalPeriod);
    }

    @Test
    @DisplayName("Test 8: a delivery into a closed period is refused and writes nothing")
    void deliveryIntoClosedPeriodWritesNothing() throws Exception {
        UUID[] order = confirmedOrder(product, "10", "70.0000");
        closePeriod();

        MvcResult delivered = deliver(order[0], order[1], "10");

        assertThat(delivered.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(delivered).get("code").stringValue()).isEqualTo("ACCOUNTING.PERIOD_CLOSED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales.delivery WHERE sales_order_id = ?",
                Integer.class, order[0])).isZero();
        assertThat(onHand(product)).isEqualByComparingTo("100");
        assertThat(jdbc.queryForObject("SELECT status FROM sales.sales_order WHERE id = ?",
                String.class, order[0])).isEqualTo("CONFIRMED");
        assertThat(jdbc.queryForObject("""
                SELECT sum(quantity - quantity_consumed) FROM inventory.stock_reservation
                WHERE source_doc_id = ? AND status = 'ACTIVE'
                """, BigDecimal.class, order[0])).isEqualByComparingTo("10");
    }

    @Test
    @DisplayName("Test 8: an invoice into a closed period is refused and writes nothing")
    void invoiceIntoClosedPeriodWritesNothing() throws Exception {
        UUID[] order = confirmedOrder(product, "10", "70.0000");
        MvcResult delivered = deliver(order[0], order[1], "10");
        UUID deliveryLineId = UUID.fromString(body(delivered).get("lines").get(0).get("id").stringValue());
        closePeriod();

        MvcResult invoiced = invoice(deliveryLineId, "10", "70.0000");

        assertThat(invoiced.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(invoiced).get("code").stringValue()).isEqualTo("ACCOUNTING.PERIOD_CLOSED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales.sales_invoice WHERE customer_id = ?",
                Integer.class, customer)).isZero();
    }

    @Test
    @DisplayName("Test 8: a quick sale into a closed period is refused and writes nothing at all")
    void quickSaleIntoClosedPeriodWritesNothing() throws Exception {
        closePeriod();

        MvcResult result = postJson(QUICK_SALE, """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":5,"unitPrice":75.0000}],
                 "amountPaidNow":375.0000,"paymentMethod":"CASH"}
                """.formatted(organization, branch, warehouse, customer, product, baseUom));

        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(result).get("code").stringValue()).isEqualTo("ACCOUNTING.PERIOD_CLOSED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales.sales_order WHERE customer_id = ?",
                Integer.class, customer)).isZero();
        assertThat(onHand(product)).isEqualByComparingTo("100");
    }

    // Zero-value documents post nothing, but must still respect the fiscal calendar — module-auditor
    // and definition-of-done-auditor, seventh pass: each of these was accepted before the fix.

    @Test
    @DisplayName("Test 8: a zero-cost delivery into a closed period is refused and writes nothing")
    void zeroCostDeliveryIntoClosedPeriodIsRefused() throws Exception {
        UUID[] order = confirmedOrder(zeroCostProduct, "10", "5.0000");
        closePeriod();

        MvcResult delivered = deliver(order[0], order[1], "10");

        assertThat(delivered.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(delivered).get("code").stringValue()).isEqualTo("ACCOUNTING.PERIOD_CLOSED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales.delivery WHERE sales_order_id = ?",
                Integer.class, order[0])).isZero();
        assertThat(onHand(zeroCostProduct)).isEqualByComparingTo("100");
    }

    @Test
    @DisplayName("Test 8: a zero-cost delivery dated where no fiscal period exists is refused")
    void zeroCostDeliveryWithNoPeriodIsRefused() throws Exception {
        UUID[] order = confirmedOrder(zeroCostProduct, "10", "5.0000");

        MvcResult delivered = postJson(DELIVERIES, """
                {"salesOrderId":"%s","occurredAt":"1999-01-01T09:00:00Z",
                 "lines":[{"salesOrderLineId":"%s","quantity":10}]}
                """.formatted(order[0], order[1]));

        assertThat(delivered.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(delivered).get("code").stringValue()).isEqualTo("ACCOUNTING.NO_PERIOD_FOR_DATE");
        assertThat(onHand(zeroCostProduct)).isEqualByComparingTo("100");
    }

    @Test
    @DisplayName("Test 8: reversing a zero-cost delivery into a closed period is refused")
    void zeroCostReversalIntoClosedPeriodIsRefused() throws Exception {
        UUID[] order = confirmedOrder(zeroCostProduct, "10", "5.0000");
        UUID deliveryId = UUID.fromString(body(deliver(order[0], order[1], "10")).get("id").stringValue());
        closePeriod();

        MvcResult reversed = reverse(deliveryId);

        assertThat(reversed.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(reversed).get("code").stringValue()).isEqualTo("ACCOUNTING.PERIOD_CLOSED");
        assertThat(onHand(zeroCostProduct)).isEqualByComparingTo("90");
    }

    @Test
    @DisplayName("Test 8: a free invoice into a closed period is refused and writes nothing")
    void freeInvoiceIntoClosedPeriodIsRefused() throws Exception {
        UUID[] order = confirmedOrder(product, "2", "0.0000");
        UUID deliveryLineId = UUID.fromString(
                body(deliver(order[0], order[1], "2")).get("lines").get(0).get("id").stringValue());
        closePeriod();

        MvcResult invoiced = invoice(deliveryLineId, "2", "0.0000");

        assertThat(invoiced.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(invoiced).get("code").stringValue()).isEqualTo("ACCOUNTING.PERIOD_CLOSED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales.sales_invoice WHERE customer_id = ?",
                Integer.class, customer)).isZero();
    }

    @Test
    @DisplayName("a quick sale of free goods that also takes a payment is refused by name, writing nothing")
    void freeQuickSaleWithPaymentIsRefused() throws Exception {
        MvcResult result = postJson(QUICK_SALE, """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":3,"unitPrice":0}],
                 "amountPaidNow":10.0000,"paymentMethod":"CASH"}
                """.formatted(organization, branch, warehouse, customer, zeroCostProduct, baseUom));

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(result).get("code").stringValue()).isEqualTo("SALES.QUICK_SALE_NOTHING_TO_PAY");
        assertThat(onHand(zeroCostProduct)).isEqualByComparingTo("100");
    }

    @Test
    @DisplayName("a receipt against the customer's own free invoice says there is nothing to pay, not 'not found'")
    void receiptAgainstFreeInvoiceIsNotPayable() throws Exception {
        UUID[] order = confirmedOrder(product, "2", "0.0000");
        UUID deliveryLineId = UUID.fromString(
                body(deliver(order[0], order[1], "2")).get("lines").get(0).get("id").stringValue());
        UUID invoiceId = UUID.fromString(body(invoice(deliveryLineId, "2", "0.0000")).get("id").stringValue());

        MvcResult receipt = postJson("/api/v1/customer-receipts", """
                {"organizationId":"%s","branchId":"%s","customerId":"%s","amount":10.0000,
                 "paymentMethod":"CASH","occurredAt":"2026-09-25T09:00:00Z",
                 "paidDocumentType":"SALES_INVOICE","paidDocumentId":"%s"}
                """.formatted(organization, branch, customer, invoiceId));

        assertThat(receipt.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(receipt).get("code").stringValue()).isEqualTo("SALES.PAID_DOCUMENT_NOT_PAYABLE");
    }

    @Test
    @DisplayName("a paid quick sale whose invoice total only rounds to zero is refused by name, writing "
            + "nothing — not just when every price is exactly zero")
    void quickSaleWhoseTotalRoundsToZeroIsNothingToPay() throws Exception {
        MvcResult result = postJson(QUICK_SALE, """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":0.000001,"unitPrice":0.0001}],
                 "amountPaidNow":1.0000,"paymentMethod":"CASH"}
                """.formatted(organization, branch, warehouse, customer, zeroCostProduct, baseUom));

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(result).get("code").stringValue()).isEqualTo("SALES.QUICK_SALE_NOTHING_TO_PAY");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales.sales_order WHERE customer_id = ?",
                Integer.class, customer)).isZero();
    }

    @Test
    @DisplayName("a receipt against an invoice whose total only rounds to zero is not payable, not 'not found'")
    void receiptAgainstInvoiceRoundingToZeroIsNotPayable() throws Exception {
        UUID[] order = confirmedOrder(zeroCostProduct, "0.000001", "0.0001");
        UUID deliveryLineId = UUID.fromString(
                body(deliver(order[0], order[1], "0.000001")).get("lines").get(0).get("id").stringValue());
        MvcResult invoiced = invoice(deliveryLineId, "0.000001", "0.0001");
        assertThat(invoiced.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(invoiced).get("paymentStatus").stringValue()).isEqualTo("PAID");

        MvcResult receipt = postJson("/api/v1/customer-receipts", """
                {"organizationId":"%s","branchId":"%s","customerId":"%s","amount":1.0000,
                 "paymentMethod":"CASH","occurredAt":"2026-09-25T09:00:00Z",
                 "paidDocumentType":"SALES_INVOICE","paidDocumentId":"%s"}
                """.formatted(organization, branch, customer, body(invoiced).get("id").stringValue()));

        assertThat(receipt.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(receipt).get("code").stringValue()).isEqualTo("SALES.PAID_DOCUMENT_NOT_PAYABLE");
    }

    @Test
    @DisplayName("an order quantity that rounds to zero in the base unit is refused by name")
    void quantityBelowBaseUnitPrecisionIsRefused() throws Exception {
        UUID millilitre = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Millilitre') RETURNING id
                """, UUID.class, unique("ML"));
        jdbc.update("""
                INSERT INTO catalog.uom_conversion (product_id, from_uom_id, to_uom_id, factor)
                VALUES (?, ?, ?, 0.001)
                """, product, millilitre, baseUom);

        MvcResult created = postJson(SALES_ORDERS, """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":0.0004,"unitPrice":1.0000}]}
                """.formatted(organization, branch, warehouse, customer, product, millilitre));

        assertThat(created.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(created).get("code").stringValue()).isEqualTo("SALES.QUANTITY_BELOW_BASE_UNIT_PRECISION");
    }

    // ---------------------------------------------------------------- exact UoM pricing (plan 15)

    /** A DOZEN unit worth 12 of the product's base unit. */
    private UUID dozenOf(UUID productId) {
        UUID dozen = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Dozen') RETURNING id
                """, UUID.class, unique("DZ"));
        jdbc.update("""
                INSERT INTO catalog.uom_conversion (product_id, from_uom_id, to_uom_id, factor)
                VALUES (?, ?, ?, 12)
                """, productId, dozen, baseUom);
        return dozen;
    }

    @Test
    @DisplayName("a quick sale of 3 DOZEN @ 100 paid 300 bills exactly 300.0000 and is PAID — "
            + "previously 299.9988, so paying 300 was refused as an over-allocation")
    void quickSaleInAnotherUnitBillsTheQuoteExactly() throws Exception {
        UUID dozen = dozenOf(product);

        MvcResult result = postJson(QUICK_SALE, """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":3,"unitPrice":100}],
                 "amountPaidNow":300,"paymentMethod":"CASH"}
                """.formatted(organization, branch, warehouse, customer, product, dozen));

        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString())
                .isEqualTo(201);
        JsonNode invoice = body(result).get("invoice");
        assertThat(jdbc.queryForObject("SELECT sum(line_total) FROM sales.sales_invoice_line WHERE sales_invoice_id = ?",
                BigDecimal.class, UUID.fromString(invoice.get("id").stringValue()))).isEqualByComparingTo("300.0000");
        assertThat(invoice.get("paymentStatus").stringValue()).isEqualTo("PAID");
        assertThat(invoice.get("amountOutstanding").decimalValue()).isEqualByComparingTo("0");
        assertThat(body(result).get("order").get("lines").get(0).get("lineTotal").decimalValue())
                .isEqualByComparingTo("300.0000");
        assertThat(trialBalance()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("a staged order of 3 DOZEN @ 100, delivered in two parts and invoiced with no price, "
            + "bills exactly 300.0000 in total")
    void stagedInvoiceWithoutPriceBillsTheQuote() throws Exception {
        UUID dozen = dozenOf(product);
        MvcResult created = postJson(SALES_ORDERS, """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":3,"unitPrice":100}]}
                """.formatted(organization, branch, warehouse, customer, product, dozen));
        UUID orderId = UUID.fromString(body(created).get("id").stringValue());
        UUID lineId = UUID.fromString(body(created).get("lines").get(0).get("id").stringValue());
        assertThat(postJson(SALES_ORDERS + "/" + orderId + "/confirm", "").getResponse().getStatus())
                .isEqualTo(200);

        BigDecimal billed = BigDecimal.ZERO;
        for (String part : new String[] {"7", "29"}) {  // base units; 7/36 of 300 does not divide evenly
            UUID deliveryLineId = UUID.fromString(body(deliver(orderId, lineId, part))
                    .get("lines").get(0).get("id").stringValue());
            MvcResult invoiced = postJson(SALES_INVOICES, """
                    {"organizationId":"%s","branchId":"%s","customerId":"%s",
                     "occurredAt":"2026-09-23T09:00:00Z",
                     "lines":[{"deliveryLineId":"%s","quantity":%s}]}
                    """.formatted(organization, branch, customer, deliveryLineId, part));
            assertThat(invoiced.getResponse().getStatus()).as(invoiced.getResponse().getContentAsString())
                    .isEqualTo(201);
            billed = billed.add(jdbc.queryForObject("""
                    SELECT line_total FROM sales.sales_invoice_line WHERE delivery_line_id = ?
                    """, BigDecimal.class, deliveryLineId));
        }
        // 7/36 x 300 = 58.3333 and 29/36 x 300 = 241.6667: each rounded once, summing to the quote.
        assertThat(billed).isEqualByComparingTo("300.0000");
        assertThat(trialBalance()).isEqualByComparingTo("0");
    }

    // ---------------------------------------------------------------- Test 2

    @Test
    @DisplayName("Test 2: after deliver, reverse, re-deliver and a quick sale, the stock ledger replays "
            + "to every balance, and every reserved quantity equals its active reservations")
    void stockLedgerReplaysAfterSalesActivity() throws Exception {
        UUID[] order = confirmedOrder(product, "30", "70.0000");
        MvcResult first = deliver(order[0], order[1], "12");
        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        assertThat(reverse(UUID.fromString(body(first).get("id").stringValue())).getResponse().getStatus())
                .isEqualTo(201);
        assertThat(deliver(order[0], order[1], "20").getResponse().getStatus()).isEqualTo(201);
        assertThat(postJson(QUICK_SALE, """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T15:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":4,"unitPrice":75.0000}]}
                """.formatted(organization, branch, warehouse, customer, product, baseUom))
                .getResponse().getStatus()).isEqualTo(201);

        // Both sides of each comparison, joined in full: a balance with no movements, or a group
        // of movements with no balance, surfaces as a mismatch instead of being skipped.
        List<Map<String, Object>> onHandMismatches = jdbc.queryForList("""
                SELECT coalesce(m.product_id, b.product_id) AS product_id,
                       coalesce(m.batch_id, b.batch_id) AS batch_id,
                       m.total AS replayed, b.quantity_on_hand AS stored
                FROM (SELECT product_id, batch_id, sum(quantity) AS total FROM inventory.stock_movement
                      WHERE warehouse_id = ? GROUP BY product_id, batch_id) m
                FULL OUTER JOIN (SELECT product_id, batch_id, quantity_on_hand FROM inventory.stock_balance
                                 WHERE warehouse_id = ?) b
                  ON b.product_id = m.product_id AND b.batch_id = m.batch_id
                WHERE m.total IS DISTINCT FROM b.quantity_on_hand
                """, warehouse, warehouse);
        assertThat(onHandMismatches).as("stock_balance vs replayed stock_movement").isEmpty();
        // 100 - 12 + 12 - 20 - 4
        assertThat(onHand(product)).isEqualByComparingTo("76");

        List<Map<String, Object>> reservedMismatches = jdbc.queryForList("""
                SELECT coalesce(r.product_id, b.product_id) AS product_id,
                       coalesce(r.batch_id, b.batch_id) AS batch_id,
                       coalesce(r.held, 0) AS held, coalesce(b.quantity_reserved, 0) AS reserved
                FROM (SELECT product_id, batch_id, sum(quantity - quantity_consumed) AS held
                      FROM inventory.stock_reservation WHERE warehouse_id = ? AND status = 'ACTIVE'
                      GROUP BY product_id, batch_id) r
                FULL OUTER JOIN (SELECT product_id, batch_id, quantity_reserved FROM inventory.stock_balance
                                 WHERE warehouse_id = ?) b
                  ON b.product_id = r.product_id AND b.batch_id = r.batch_id
                WHERE coalesce(r.held, 0) <> coalesce(b.quantity_reserved, 0)
                   OR (r.product_id IS NOT NULL AND b.product_id IS NULL)
                """, warehouse, warehouse);
        assertThat(reservedMismatches).as("stock_balance.quantity_reserved vs active reservations").isEmpty();
        // The order's 10 still-undelivered units remain held.
        assertThat(jdbc.queryForObject("""
                SELECT sum(quantity_reserved) FROM inventory.stock_balance
                WHERE warehouse_id = ? AND product_id = ?
                """, BigDecimal.class, warehouse, product)).isEqualByComparingTo("10");
        assertThat(trialBalance()).isEqualByComparingTo("0");
    }
}
