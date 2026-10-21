package com.oakebase.accounting;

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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * The golden of how payments settle documents (core plan 43, X3a): part payments, a full settlement, a payment that is too
 * large, and the statements, payment status and paid-document link that result - for a customer and for a supplier. It was
 * recorded from the code as it stood <em>before</em> matching moved from whole journal entries to journal lines, and it
 * must stay green unchanged: the move changes how the books are stored, not one figure anyone reads.
 *
 * <p>Only the HTTP surface is read, so the golden does not depend on the allocation table's shape. Document ids are
 * replaced by the labels this test gave them. If it ever needs its expectation edited, the books changed - say so in the
 * commit, not just here.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("settlement: the golden")
class AllocationGoldenIT extends AbstractIntegrationTest {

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
    private UUID shop;
    private UUID depot;
    private UUID litre;
    private UUID milk;
    private UUID customer;
    private UUID supplier;
    private final Map<String, String> labels = new HashMap<>();
    private int day = 8;

    @BeforeEach
    void seed() {
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        org = TestIdentities.organization(jdbc, "ALG");
        TestIdentities.withBooks(jdbc, org);
        TestIdentities.transitLocation(jdbc, org);
        for (String[] account : new String[][]{
                {"5000", "COGS", "EXPENSE", "DEBIT", "COGS"}, {"1100", "AR", "ASSET", "DEBIT", "AR_CONTROL"},
                {"4000", "Sales", "INCOME", "CREDIT", "SALES_REVENUE"}, {"1110", "Cash", "ASSET", "DEBIT", "CASH"},
                {"1120", "Bank", "ASSET", "DEBIT", "BANK"}, {"2000", "AP", "LIABILITY", "CREDIT", "AP_CONTROL"}}) {
            jdbc.update("INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, role) VALUES (?, ?, ?, ?, ?, ?)",
                    org, account[0], account[1], account[2], account[3], account[4]);
        }
        shop = TestIdentities.location(jdbc, org, "SH", null, null, "STORE", "HOLD_STOCK", "SELL", "RECEIVE");
        depot = TestIdentities.location(jdbc, org, "WH", null, null, "WAREHOUSE", "HOLD_STOCK", "RECEIVE");
        litre = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id", UUID.class, UniqueCode.of("L"));
        milk = jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Milk', ?) RETURNING id",
                UUID.class, org, UniqueCode.of("MILK"), litre);
        jdbc.update("INSERT INTO inventory.stock_balance (location_id, product_id, quantity_on_hand, avg_unit_cost) VALUES (?, ?, 1000, 50.0000)", shop, milk);
        customer = jdbc.queryForObject("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop A') RETURNING id",
                UUID.class, org, UniqueCode.of("CU"));
        supplier = jdbc.queryForObject("INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, 'Karim') RETURNING id",
                UUID.class, org, UniqueCode.of("SU"));
    }

    @Test
    @DisplayName("customer: two invoices, three part receipts, one that is too large - statement, status and links as recorded")
    void customerSide() throws Exception {
        String invoiceA = sell(10, 100);       // 1000
        String invoiceB = sell(5, 100);        // 500
        label(invoiceA, "INV-A");
        label(invoiceB, "INV-B");
        List<String> out = new ArrayList<>();

        out.add("receipt 400 -> A: " + receipt(400, "CASH", invoiceA, "R1"));
        out.add("receipt 500 -> B: " + receipt(500, "BANK_TRANSFER", invoiceB, "R2"));
        MvcResult tooLarge = receiptResult(700, "CASH", invoiceA);
        out.add("receipt 700 -> A (owes 600): " + tooLarge.getResponse().getStatus() + " " + json.readTree(tooLarge.getResponse().getContentAsString()).get("code").stringValue());
        out.add("receipt 600 -> A: " + receipt(600, "CASH", invoiceA, "R3"));
        MvcResult paid = receiptResult(1, "CASH", invoiceA);
        out.add("receipt 1 -> A (already paid): " + paid.getResponse().getStatus() + " " + json.readTree(paid.getResponse().getContentAsString()).get("code").stringValue());
        out.add("A: " + invoiceState(invoiceA));
        out.add("B: " + invoiceState(invoiceB));
        out.addAll(statement("/api/v1/customers/" + customer + "/statement?organizationId=" + org));

        assertThat(out).containsExactlyElementsOf(CUSTOMER);
    }

    @Test
    @DisplayName("supplier: two direct purchases, bank and cash part payments, one that is too large - statement, status and links as recorded")
    void supplierSide() throws Exception {
        String purchaseA = purchase(24, 50);   // 1200
        String purchaseB = purchase(10, 50);   // 500
        label(purchaseA, "DP-A");
        label(purchaseB, "DP-B");
        List<String> out = new ArrayList<>();

        out.add("payment 500 -> A: " + payment(500, "BANK_TRANSFER", purchaseA, "P1"));
        MvcResult tooLarge = paymentResult(900, "CASH", purchaseA);
        out.add("payment 900 -> A (owes 700): " + tooLarge.getResponse().getStatus() + " " + json.readTree(tooLarge.getResponse().getContentAsString()).get("code").stringValue());
        out.add("payment 700 -> A: " + payment(700, "CASH", purchaseA, "P2"));
        out.add("payment 200 -> B: " + payment(200, "MOBILE_BANKING", purchaseB, "P3"));
        out.add("A: " + purchaseState(purchaseA));
        out.add("B: " + purchaseState(purchaseB));
        out.addAll(statement("/api/v1/suppliers/" + supplier + "/statement?organizationId=" + org));

        assertThat(out).containsExactlyElementsOf(SUPPLIER);
    }

    // ------------------------------------------------------------------ the recorded output

    private static final List<String> CUSTOMER = List.of(
            "receipt 400 -> A: 201 R1 pays INV-A",
            "receipt 500 -> B: 201 R2 pays INV-B",
            "receipt 700 -> A (owes 600): 409 ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE",
            "receipt 600 -> A: 201 R3 pays INV-A",
            "receipt 1 -> A (already paid): 409 ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE",
            "A: PAID outstanding 0.0000",
            "B: PAID outstanding 0.0000",
            "stmt SALES_INVOICE INV-A amount 1000.0000 outstanding 0.0000 settles - running 1000.0000",
            "stmt SALES_INVOICE INV-B amount 500.0000 outstanding 0.0000 settles - running 1500.0000",
            "stmt RECEIPT R1 amount 400.0000 outstanding - settles INV-A running 1100.0000",
            "stmt RECEIPT R2 amount 500.0000 outstanding - settles INV-B running 600.0000",
            "stmt RECEIPT R3 amount 600.0000 outstanding - settles INV-A running 0.0000");

    private static final List<String> SUPPLIER = List.of(
            "payment 500 -> A: 201 P1 pays DP-A",
            "payment 900 -> A (owes 700): 409 ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE",
            "payment 700 -> A: 201 P2 pays DP-A",
            "payment 200 -> B: 201 P3 pays DP-B",
            "A: PAID outstanding 0.0000",
            "B: PARTIALLY_PAID outstanding 300.0000",
            "stmt DIRECT_PURCHASE DP-A amount 1200.0000 outstanding 0.0000 settles - running 1200.0000",
            "stmt DIRECT_PURCHASE DP-B amount 500.0000 outstanding 300.0000 settles - running 1700.0000",
            "stmt PAYMENT P1 amount 500.0000 outstanding - settles DP-A running 1200.0000",
            "stmt PAYMENT P2 amount 700.0000 outstanding - settles DP-A running 500.0000",
            "stmt PAYMENT P3 amount 200.0000 outstanding - settles DP-B running 300.0000");

    // ------------------------------------------------------------------ helpers

    private Instant at() {
        return Instant.now().minus(day--, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
    }

    private void label(String id, String label) {
        labels.put(id, label);
    }

    private String labelOf(String id) {
        return id == null ? "-" : labels.getOrDefault(id, "?");
    }

    private String sell(int quantity, int price) throws Exception {
        Instant when = at();
        JsonNode order = json.readTree(send("/api/v1/sales-orders", """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":%d,"unitPrice":%d}]}"""
                .formatted(org, shop, customer, when, milk, litre, quantity, price)));
        String orderId = order.get("id").stringValue();
        JsonNode confirmed = json.readTree(send("/api/v1/sales-orders/" + orderId + "/confirm", null));
        JsonNode delivery = json.readTree(send("/api/v1/deliveries", """
                {"salesOrderId":"%s","occurredAt":"%s","memo":"t","lines":[{"salesOrderLineId":"%s","quantity":%d}]}"""
                .formatted(orderId, when, confirmed.get("lines").get(0).get("id").stringValue(), quantity)));
        return json.readTree(send("/api/v1/sales-invoices", """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"%s","memo":"t",
                 "lines":[{"deliveryLineId":"%s","quantity":%d,"unitPrice":%d}]}"""
                .formatted(org, shop, customer, when, delivery.get("lines").get(0).get("id").stringValue(), quantity, price)))
                .get("id").stringValue();
    }

    private String purchase(int quantity, int cost) throws Exception {
        return json.readTree(send("/api/v1/direct-purchases", """
                {"organizationId":"%s","locationId":"%s","supplierId":"%s","occurredAt":"%s","memo":"t",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":%d,"unitCost":%d}]}"""
                .formatted(org, depot, supplier, at(), milk, litre, quantity, cost))).get("id").stringValue();
    }

    private MvcResult receiptResult(int amount, String method, String invoiceId) throws Exception {
        return mvc.perform(post("/api/v1/customer-receipts").header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content("""
                        {"organizationId":"%s","locationId":"%s","customerId":"%s","amount":%d,"paymentMethod":"%s","occurredAt":"%s",
                         "paidDocumentType":"SALES_INVOICE","paidDocumentId":"%s"}""".formatted(org, shop, customer, amount, method, at(), invoiceId))).andReturn();
    }

    private String receipt(int amount, String method, String invoiceId, String label) throws Exception {
        MvcResult result = receiptResult(amount, method, invoiceId);
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
        JsonNode body = json.readTree(result.getResponse().getContentAsString());
        label(body.get("id").stringValue(), label);
        return "201 " + label + " pays " + labelOf(body.get("paidDocumentId").stringValue());
    }

    private MvcResult paymentResult(int amount, String method, String purchaseId) throws Exception {
        return mvc.perform(post("/api/v1/supplier-payments").header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content("""
                        {"organizationId":"%s","supplierId":"%s","amount":%d,"paymentMethod":"%s","occurredAt":"%s","memo":"t",
                         "paidDocumentType":"DIRECT_PURCHASE","paidDocumentId":"%s"}""".formatted(org, supplier, amount, method, at(), purchaseId))).andReturn();
    }

    private String payment(int amount, String method, String purchaseId, String label) throws Exception {
        MvcResult result = paymentResult(amount, method, purchaseId);
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
        JsonNode body = json.readTree(result.getResponse().getContentAsString());
        label(body.get("id").stringValue(), label);
        return "201 " + label + " pays " + labelOf(body.get("paidDocumentId").stringValue());
    }

    private String invoiceState(String id) throws Exception {
        JsonNode invoice = json.readTree(read("/api/v1/sales-invoices/" + id));
        return invoice.get("paymentStatus").stringValue() + " outstanding " + invoice.get("amountOutstanding").asDecimal().toPlainString();
    }

    private String purchaseState(String id) throws Exception {
        JsonNode purchase = json.readTree(read("/api/v1/direct-purchases/" + id));
        return purchase.get("paymentStatus").stringValue() + " outstanding " + purchase.get("amountOutstanding").asDecimal().toPlainString();
    }

    /** A statement as text: document, amount, what is outstanding on it, which document it settled, the running balance. */
    private List<String> statement(String path) throws Exception {
        List<String> lines = new ArrayList<>();
        for (JsonNode row : json.readTree(read(path))) {
            lines.add("stmt " + row.get("documentType").stringValue() + " " + labelOf(row.get("documentId").stringValue())
                    + " amount " + row.get("amount").asDecimal().toPlainString()
                    + " outstanding " + (row.get("amountOutstanding").isNull() ? "-" : row.get("amountOutstanding").asDecimal().toPlainString())
                    + " settles " + labelOf(row.get("settledDocumentId").isNull() ? null : row.get("settledDocumentId").stringValue())
                    + " running " + row.get("runningBalance").asDecimal().toPlainString());
        }
        return lines;
    }

    private String read(String path) throws Exception {
        MvcResult result = mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer)).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        return result.getResponse().getContentAsString();
    }

    private String send(String path, String body) throws Exception {
        MockHttpServletRequestBuilder request = post(path).header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON);
        MvcResult result = mvc.perform(body == null ? request : request.content(body)).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isLessThan(300);
        return result.getResponse().getContentAsString();
    }
}
