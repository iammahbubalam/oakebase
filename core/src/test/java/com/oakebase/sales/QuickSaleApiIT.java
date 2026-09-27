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
 * HTTP vertical slice for {@code QuickSaleService} — one call driving
 * create → confirm → deliver → invoice (→ receipt, when paid) through the exact same aggregates and
 * services the staged flow uses (plan 14's own "Why": no parallel "instant sale" document type).
 * Fixtures are raw SQL, never built through a service, same reasoning every other {@code *ApiIT} in
 * this codebase already gives.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("quick sale API")
class QuickSaleApiIT extends AbstractIntegrationTest {

    private static final String QUICK_SALE = "/api/v1/sales-orders/quick-sale";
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
    private UUID cashAccount;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Dairy Co') RETURNING id
                """, UUID.class, unique("QS"));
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
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Walk-in')
                RETURNING id
                """, UUID.class, organization, unique("CUST"));

        cogsAccount = account("5000", "COGS", "EXPENSE", "DEBIT", "COGS");
        inventoryAccount = account("1300", "Inventory", "ASSET", "DEBIT", "INVENTORY");
        arAccount = account("1100", "Accounts Receivable", "ASSET", "DEBIT", "AR_CONTROL");
        revenueAccount = account("4000", "Sales Revenue", "INCOME", "CREDIT", "SALES_REVENUE");
        cashAccount = account("1010", "Cash", "ASSET", "DEBIT", "CASH");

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

    @Test
    @DisplayName("a walk-in buys 5L, pays cash on the spot: one call, four documents, PAID, stock -5")
    void quickSaleFullyPaidGoldenPath() throws Exception {
        MvcResult result = postJson(QUICK_SALE, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":5,"unitPrice":75.0000}],
                 "amountPaidNow":375.0000,"paymentMethod":"CASH"}
                """.formatted(organization, branch, warehouse, customer, product, baseUom));
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode response = body(result);

        assertThat(response.get("order").get("status").stringValue()).isEqualTo("DELIVERED");
        assertThat(response.get("delivery").get("lines").get(0).get("quantity").decimalValue())
                .isEqualByComparingTo("5");
        assertThat(response.get("invoice").get("paymentStatus").stringValue()).isEqualTo("PAID");
        assertThat(response.get("invoice").get("amountOutstanding").decimalValue())
                .isEqualByComparingTo("0.0000");
        assertThat(response.get("receipt").isNull()).isFalse();
        assertThat(response.get("receipt").get("amount").decimalValue()).isEqualByComparingTo("375.0000");

        assertThat(jdbc.queryForObject(
                "select quantity_on_hand from inventory.stock_balance where warehouse_id = ? and product_id = ?",
                BigDecimal.class, warehouse, product)).isEqualByComparingTo("995");

        assertThat(ledger.accountBalance(cogsAccount, null)).isEqualByComparingTo("250.0000");
        assertThat(ledger.accountBalance(inventoryAccount, null)).isEqualByComparingTo("-250.0000");
        assertThat(ledger.accountBalance(arAccount, null)).isEqualByComparingTo("0.0000");
        assertThat(ledger.accountBalance(revenueAccount, null)).isEqualByComparingTo("-375.0000");
        assertThat(ledger.accountBalance(cashAccount, null)).isEqualByComparingTo("375.0000");

        assertThat(ledger.trialBalance(organization, null, null).stream()
                        .map(row -> row.net()).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("a quick sale left unpaid produces no receipt and settles later like any staged sale")
    void quickSaleLeftUnpaidSettledLater() throws Exception {
        MvcResult result = postJson(QUICK_SALE, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":5,"unitPrice":75.0000}]}
                """.formatted(organization, branch, warehouse, customer, product, baseUom));
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode response = body(result);
        assertThat(response.get("receipt").isNull()).isTrue();
        assertThat(response.get("invoice").get("paymentStatus").stringValue()).isEqualTo("UNPAID");
        UUID invoiceId = UUID.fromString(response.get("invoice").get("id").stringValue());

        MvcResult receiptResult = postJson("/api/v1/customer-receipts", key(), """
                {"organizationId":"%s","branchId":"%s","customerId":"%s","amount":375.0000,
                 "paymentMethod":"CASH","occurredAt":"2026-09-23T09:00:00Z",
                 "paidDocumentType":"SALES_INVOICE","paidDocumentId":"%s"}
                """.formatted(organization, branch, customer, invoiceId));
        assertThat(receiptResult.getResponse().getStatus()).isEqualTo(201);

        JsonNode invoiceAfter = body(perform(get(SALES_INVOICES + "/" + invoiceId)).andReturn());
        assertThat(invoiceAfter.get("paymentStatus").stringValue()).isEqualTo("PAID");
    }

    @Test
    @DisplayName("amountPaidNow without paymentMethod is a clean validation error, not an NPE-driven 500")
    void amountPaidNowWithoutPaymentMethodRejected() throws Exception {
        MvcResult result = postJson(QUICK_SALE, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":5,"unitPrice":75.0000}],
                 "amountPaidNow":375.0000}
                """.formatted(organization, branch, warehouse, customer, product, baseUom));
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(result).get("code").stringValue())
                .isEqualTo("SALES.QUICK_SALE_PAYMENT_METHOD_REQUIRED");

        assertThat(jdbc.queryForObject(
                "select count(*) from sales.sales_order where organization_id = ? and customer_id = ?",
                Integer.class, organization, customer)).isEqualTo(0);
    }

    @Test
    @DisplayName("replaying the same key creates nothing again — order, delivery, invoice and "
            + "receipt all stay at one row each")
    void replayCreatesNothing() throws Exception {
        String idempotencyKey = key();
        String requestBody = """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":5,"unitPrice":75.0000}],
                 "amountPaidNow":375.0000,"paymentMethod":"CASH"}
                """.formatted(organization, branch, warehouse, customer, product, baseUom);

        MvcResult first = postJson(QUICK_SALE, idempotencyKey, requestBody);
        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        UUID orderId = UUID.fromString(body(first).get("order").get("id").stringValue());

        MvcResult replay = postJson(QUICK_SALE, idempotencyKey, requestBody);
        assertThat(replay.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(replay).get("order").get("id").stringValue()).isEqualTo(orderId.toString());

        // Filtered by organization/customer, not by the first response's own orderId — a replay bug
        // that created a *second*, different order under the same key would leave the original row
        // untouched, so counting only that one id could never catch it (definition-of-done-auditor,
        // third pass: the original version of this test did exactly that for order and delivery,
        // making those two assertions structurally unable to fail regardless of what a replay did).
        assertThat(jdbc.queryForObject(
                "select count(*) from sales.sales_order where organization_id = ? and customer_id = ?",
                Integer.class, organization, customer)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select count(*) from sales.delivery where organization_id = ? and customer_id = ?",
                Integer.class, organization, customer)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select count(*) from sales.sales_invoice where organization_id = ? and customer_id = ?",
                Integer.class, organization, customer)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select count(*) from sales.customer_receipt where organization_id = ? and customer_id = ?",
                Integer.class, organization, customer)).isEqualTo(1);
        // payment_allocation is what plan 14 itself names as part of what a quick-sale replay must
        // not duplicate — the receipt count above proves the document wasn't duplicated, not that
        // its allocation to the invoice wasn't.
        assertThat(jdbc.queryForObject("""
                select count(*) from accounting.payment_allocation pa
                join sales.customer_receipt r on r.organization_id = ? and r.customer_id = ?
                where pa.payment_journal_entry_id in (
                    select je.id from accounting.journal_entry je
                    where je.source_doc_type = 'RECEIPT' and je.source_doc_id = r.id
                )
                """, Integer.class, organization, customer)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- buyer named at the counter (plan 16)

    private String counterSale(String buyerField) {
        return """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s",%s,
                 "occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitPrice":75.0000}]}
                """.formatted(organization, branch, warehouse, buyerField, product, baseUom);
    }

    private int customersWithPhone(String phone) {
        return jdbc.queryForObject("SELECT count(*) FROM customer.customer WHERE organization_id = ? AND phone = ?",
                Integer.class, organization, phone);
    }

    @Test
    @DisplayName("a new buyer named at the counter is registered with the sale; the same phone next "
            + "time is the same customer; a replay registers nobody new (Test 5)")
    void newCustomerAtTheCounter() throws Exception {
        String buyer = "\"newCustomer\":{\"name\":\"Rahim\",\"phone\":\"01711-777 888\",\"priceCategory\":\"RETAIL\"}";
        String replayKey = key();

        MvcResult first = postJson(QUICK_SALE, replayKey, counterSale(buyer));
        assertThat(first.getResponse().getStatus()).as(first.getResponse().getContentAsString()).isEqualTo(201);
        String customerId = body(first).get("order").get("customerId").stringValue();
        assertThat(customersWithPhone("01711777888")).isOne();

        MvcResult replay = postJson(QUICK_SALE, replayKey, counterSale(buyer));
        assertThat(body(replay).get("order").get("id")).as("the stored response, not a second sale")
                .isEqualTo(body(first).get("order").get("id"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales.sales_order WHERE customer_id = ?::uuid",
                Integer.class, customerId)).as("the replay sold nothing").isOne();
        assertThat(customersWithPhone("01711777888")).isOne();

        MvcResult again = postJson(QUICK_SALE, key(), counterSale(buyer.replace("Rahim", "Rahim Uddin")));
        assertThat(again.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(again).get("order").get("customerId").stringValue()).isEqualTo(customerId);
        assertThat(customersWithPhone("01711777888")).isOne();
    }

    @Test
    @DisplayName("a quick sale names its buyer by id or as a new customer — exactly one")
    void exactlyOneBuyer() throws Exception {
        MvcResult neither = postJson(QUICK_SALE, key(), counterSale("\"memo\":\"no buyer\""));
        assertThat(neither.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(neither).get("code").stringValue()).isEqualTo("SALES.QUICK_SALE_CUSTOMER_REQUIRED");

        MvcResult both = postJson(QUICK_SALE, key(), counterSale("\"customerId\":\"" + customer
                + "\",\"newCustomer\":{\"name\":\"X\",\"phone\":\"01711000111\"}"));
        assertThat(both.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(both).get("code").stringValue()).isEqualTo("SALES.QUICK_SALE_CUSTOMER_REQUIRED");
    }

    @Test
    @DisplayName("a counter line with no price takes the customer's price; changing the price later "
            + "leaves the invoice already issued exactly as it was")
    void autoFilledPriceAndIssuedInvoiceNeverRepriced() throws Exception {
        jdbc.update("""
                INSERT INTO sales.customer_price (organization_id, customer_id, product_id, uom_id, unit_price, effective_from)
                VALUES (?, ?, ?, ?, 85, TIMESTAMPTZ '2026-09-01 00:00:00+00')
                """, organization, customer, product, baseUom);
        MvcResult sold = postJson(QUICK_SALE, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":2}]}
                """.formatted(organization, branch, warehouse, customer, product, baseUom));
        assertThat(sold.getResponse().getStatus()).as(sold.getResponse().getContentAsString()).isEqualTo(201);
        JsonNode invoice = body(sold).get("invoice");
        assertThat(invoice.get("lines").get(0).get("unitPrice").decimalValue()).isEqualByComparingTo("85");
        assertThat(invoice.get("amountOutstanding").decimalValue()).isEqualByComparingTo("170");

        jdbc.update("""
                INSERT INTO sales.customer_price (organization_id, customer_id, product_id, uom_id, unit_price, effective_from)
                VALUES (?, ?, ?, ?, 88, TIMESTAMPTZ '2026-09-22 00:00:00+00')
                """, organization, customer, product, baseUom);
        JsonNode reread = body(perform(get(SALES_INVOICES + "/" + invoice.get("id").stringValue())).andReturn());
        assertThat(reread.get("lines").get(0).get("unitPrice").decimalValue()).isEqualByComparingTo("85");
        assertThat(reread.get("amountOutstanding").decimalValue()).isEqualByComparingTo("170");
    }

    @Test
    @DisplayName("an archived customer's phone is free: the counter registers the new owner of the number")
    void archivedCustomerReleasesPhone() throws Exception {
        UUID old = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name, phone, status)
                VALUES (?, 'OLD-1', 'Moved away', '01711555666', 'ARCHIVED') RETURNING id
                """, UUID.class, organization);
        MvcResult sold = postJson(QUICK_SALE, key(),
                counterSale("\"newCustomer\":{\"name\":\"New owner\",\"phone\":\"01711555666\"}"));
        assertThat(sold.getResponse().getStatus()).as(sold.getResponse().getContentAsString()).isEqualTo(201);
        assertThat(body(sold).get("order").get("customerId").stringValue()).isNotEqualTo(old.toString());
        assertThat(customersWithPhone("01711555666")).isEqualTo(2);

        // Un-archiving the old record now would take the number back from its new owner: refused.
        MvcResult reactivate = perform(post("/api/v1/customers/" + old + "/activate")).andReturn();
        assertThat(reactivate.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(reactivate).get("code").stringValue()).isEqualTo("CUSTOMER.PHONE_TAKEN");
    }
}
