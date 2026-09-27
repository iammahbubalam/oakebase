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
 * HTTP vertical slice for {@code CustomerReceipt} — the full order -> confirm -> deliver -> invoice
 * -> receipt chain, using the {@code accounting.PaymentAllocationService} generalized this plan to
 * carry {@code customerId} alongside {@code supplierId}. Fixtures are raw SQL, never built through a
 * service, same reasoning every other {@code *ApiIT} in this codebase already gives.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("customer receipt API")
class CustomerReceiptApiIT extends AbstractIntegrationTest {

    private static final String SALES_ORDERS = "/api/v1/sales-orders";
    private static final String DELIVERIES = "/api/v1/deliveries";
    private static final String SALES_INVOICES = "/api/v1/sales-invoices";
    private static final String CUSTOMER_RECEIPTS = "/api/v1/customer-receipts";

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
    private UUID otherCustomer;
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
                """, UUID.class, unique("CR"));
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
        otherCustomer = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop B')
                RETURNING id
                """, UUID.class, organization, unique("CUSTB"));

        account("5000", "COGS", "EXPENSE", "DEBIT", "COGS");
        account("1300", "Inventory", "ASSET", "DEBIT", "INVENTORY");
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

    /** Creates, confirms, delivers and invoices a 10-unit @ 70.0000 order for {@code customer} —
     *  returns the invoice id. */
    private UUID invoicedSale() throws Exception {
        return invoice(deliveredSale());
    }

    /** Creates, confirms and delivers a 10-unit @ 70.0000 order for {@code customer} — returns the
     *  delivery line id, not yet invoiced. */
    private UUID deliveredSale() throws Exception {
        MvcResult created = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":10,"unitPrice":70.0000}]}
                """.formatted(organization, branch, warehouse, customer, product, baseUom));
        JsonNode order = body(created);
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());

        perform(post(SALES_ORDERS + "/" + orderId + "/confirm").header("Idempotency-Key", key()));

        MvcResult deliveryResult = postJson(DELIVERIES, key(), """
                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"salesOrderLineId":"%s","quantity":10}]}
                """.formatted(orderId, lineId));
        JsonNode delivery = body(deliveryResult);
        return UUID.fromString(delivery.get("lines").get(0).get("id").stringValue());
    }

    private UUID invoice(UUID deliveryLineId) throws Exception {
        MvcResult invoiceResult = postJson(SALES_INVOICES, key(), """
                {"organizationId":"%s","branchId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-23T09:00:00Z",
                 "lines":[{"deliveryLineId":"%s","quantity":10,"unitPrice":70.0000}]}
                """.formatted(organization, branch, customer, deliveryLineId));
        assertThat(invoiceResult.getResponse().getStatus()).isEqualTo(201);
        return UUID.fromString(body(invoiceResult).get("id").stringValue());
    }

    private MvcResult pay(UUID customerId, BigDecimal amount, UUID invoiceId) throws Exception {
        return postJson(CUSTOMER_RECEIPTS, key(), """
                {"organizationId":"%s","branchId":"%s","customerId":"%s","amount":%s,
                 "paymentMethod":"CASH","occurredAt":"2026-09-25T09:00:00Z",
                 "paidDocumentType":"SALES_INVOICE","paidDocumentId":"%s"}
                """.formatted(organization, branch, customerId, amount, invoiceId));
    }

    @Test
    @DisplayName("order -> confirm -> deliver -> invoice -> receipt: AR clears, Cash debited, "
            + "trial balance stays zero")
    void goldenPathFullSettlement() throws Exception {
        UUID invoiceId = invoicedSale();

        MvcResult receiptResult = pay(customer, new BigDecimal("700.0000"), invoiceId);
        assertThat(receiptResult.getResponse().getStatus()).isEqualTo(201);

        assertThat(ledger.accountBalance(arAccount, null)).isEqualByComparingTo("0.0000");
        assertThat(ledger.accountBalance(cashAccount, null)).isEqualByComparingTo("700.0000");
        assertThat(ledger.accountBalance(revenueAccount, null)).isEqualByComparingTo("-700.0000");

        JsonNode invoiceAfter = body(perform(get(SALES_INVOICES + "/" + invoiceId)).andReturn());
        assertThat(invoiceAfter.get("paymentStatus").stringValue()).isEqualTo("PAID");
        assertThat(invoiceAfter.get("amountOutstanding").decimalValue()).isEqualByComparingTo("0.0000");

        assertThat(ledger.trialBalance(organization, null, null).stream()
                        .map(row -> row.net()).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("two partial receipts settle an invoice incrementally: PARTIALLY_PAID then PAID")
    void partialThenFullSettlement() throws Exception {
        UUID invoiceId = invoicedSale();

        MvcResult first = pay(customer, new BigDecimal("400.0000"), invoiceId);
        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        JsonNode afterFirst = body(perform(get(SALES_INVOICES + "/" + invoiceId)).andReturn());
        assertThat(afterFirst.get("paymentStatus").stringValue()).isEqualTo("PARTIALLY_PAID");
        assertThat(afterFirst.get("amountOutstanding").decimalValue()).isEqualByComparingTo("300.0000");

        MvcResult second = pay(customer, new BigDecimal("300.0000"), invoiceId);
        assertThat(second.getResponse().getStatus()).isEqualTo(201);
        JsonNode afterSecond = body(perform(get(SALES_INVOICES + "/" + invoiceId)).andReturn());
        assertThat(afterSecond.get("paymentStatus").stringValue()).isEqualTo("PAID");
        assertThat(afterSecond.get("amountOutstanding").decimalValue()).isEqualByComparingTo("0.0000");
    }

    @Test
    @DisplayName("paying more than an invoice's remaining balance is refused")
    void overpaymentRejected() throws Exception {
        UUID invoiceId = invoicedSale();

        MvcResult result = pay(customer, new BigDecimal("700.0001"), invoiceId);
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(result).get("code").stringValue())
                .isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE");
    }

    @Test
    @DisplayName("a real invoice paid under a different customer's id is refused with the same code "
            + "a nonexistent invoice id gets (rule 16)")
    void payingAnotherCustomersInvoiceIsRefused() throws Exception {
        UUID invoiceId = invoicedSale();

        MvcResult result = pay(otherCustomer, new BigDecimal("700.0000"), invoiceId);
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(result).get("code").stringValue()).isEqualTo("SALES.PAID_DOCUMENT_NOT_FOUND");

        MvcResult fakeInvoice = pay(otherCustomer, new BigDecimal("700.0000"), UUID.randomUUID());
        assertThat(fakeInvoice.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(fakeInvoice).get("code").stringValue()).isEqualTo("SALES.PAID_DOCUMENT_NOT_FOUND");
    }

    @Test
    @DisplayName("archiving a customer never forgives what they owe: delivered goods can still be "
            + "invoiced, paid for and shown on a statement — but no new order can be confirmed")
    void archivedCustomerCanStillBeBilledAndCollectedFrom() throws Exception {
        UUID deliveryLineId = deliveredSale();
        UUID draftOrderId = UUID.fromString(body(postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T10:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitPrice":70.0000}]}
                """.formatted(organization, branch, warehouse, customer, product, baseUom))).get("id").stringValue());
        jdbc.update("UPDATE customer.customer SET status = 'ARCHIVED' WHERE id = ?", customer);

        UUID invoiceId = invoice(deliveryLineId);

        MvcResult receipt = pay(customer, new BigDecimal("700.0000"), invoiceId);
        assertThat(receipt.getResponse().getStatus()).isEqualTo(201);
        assertThat(ledger.accountBalance(arAccount, null)).isEqualByComparingTo("0.0000");

        MvcResult statement = perform(get("/api/v1/customers/" + customer + "/statement")
                        .param("organizationId", organization.toString()))
                .andReturn();
        assertThat(statement.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(statement)).hasSize(2);

        MvcResult newOrder = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-26T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitPrice":70.0000}]}
                """.formatted(organization, branch, warehouse, customer, product, baseUom));
        assertThat(newOrder.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(newOrder).get("code").stringValue()).isEqualTo("SALES.CUSTOMER_INACTIVE");

        MvcResult confirmed = perform(post(SALES_ORDERS + "/" + draftOrderId + "/confirm")
                .header("Idempotency-Key", key())).andReturn();
        assertThat(confirmed.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(confirmed).get("code").stringValue()).isEqualTo("SALES.CUSTOMER_INACTIVE");
    }

    @Test
    @DisplayName("an invoice or receipt naming a customer from another organization is refused exactly "
            + "like a nonexistent customer — 404 SALES.CUSTOMER_NOT_FOUND (rule 16)")
    void foreignCustomerOnInvoiceAndReceiptIsIndistinguishableFromFake() throws Exception {
        UUID otherOrganization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Other Co') RETURNING id
                """, UUID.class, unique("OTH"));
        UUID foreignCustomer = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Foreign Shop')
                RETURNING id
                """, UUID.class, otherOrganization, unique("FCUST"));
        UUID deliveryLineId = deliveredSale();

        for (UUID stranger : new UUID[] {foreignCustomer, UUID.randomUUID()}) {
            MvcResult invoice = postJson(SALES_INVOICES, key(), """
                    {"organizationId":"%s","branchId":"%s","customerId":"%s",
                     "occurredAt":"2026-09-23T09:00:00Z",
                     "lines":[{"deliveryLineId":"%s","quantity":10,"unitPrice":70.0000}]}
                    """.formatted(organization, branch, stranger, deliveryLineId));
            assertThat(invoice.getResponse().getStatus()).isEqualTo(404);
            assertThat(body(invoice).get("code").stringValue()).isEqualTo("SALES.CUSTOMER_NOT_FOUND");

            MvcResult receipt = pay(stranger, new BigDecimal("1.0000"), UUID.randomUUID());
            assertThat(receipt.getResponse().getStatus()).isEqualTo(404);
            assertThat(body(receipt).get("code").stringValue()).isEqualTo("SALES.CUSTOMER_NOT_FOUND");
        }
    }

    @Test
    @DisplayName("an invoice in an organization with no SALES_REVENUE account is refused by name and "
            + "writes nothing")
    void invoiceWithoutRevenueAccountIsRefused() throws Exception {
        UUID deliveryLineId = deliveredSale();
        jdbc.update("UPDATE accounting.account SET role = NULL WHERE id = ?", revenueAccount);

        MvcResult invoice = postJson(SALES_INVOICES, key(), """
                {"organizationId":"%s","branchId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-23T09:00:00Z",
                 "lines":[{"deliveryLineId":"%s","quantity":10,"unitPrice":70.0000}]}
                """.formatted(organization, branch, customer, deliveryLineId));

        assertThat(invoice.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(invoice).get("code").stringValue()).isEqualTo("SALES.REQUIRED_ACCOUNT_NOT_CONFIGURED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales.sales_invoice WHERE customer_id = ?",
                Integer.class, customer)).isZero();
    }

    @Test
    @DisplayName("another customer's free invoice is still a 404, not the 409 its own customer gets — "
            + "the not-payable answer must not confirm that someone else's invoice exists (rule 16)")
    void anotherCustomersFreeInvoiceIsNotFound() throws Exception {
        MvcResult created = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":2,"unitPrice":0}]}
                """.formatted(organization, branch, warehouse, customer, product, baseUom));
        UUID orderId = UUID.fromString(body(created).get("id").stringValue());
        UUID lineId = UUID.fromString(body(created).get("lines").get(0).get("id").stringValue());
        perform(post(SALES_ORDERS + "/" + orderId + "/confirm").header("Idempotency-Key", key()));
        UUID deliveryLineId = UUID.fromString(body(postJson(DELIVERIES, key(), """
                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"salesOrderLineId":"%s","quantity":2}]}
                """.formatted(orderId, lineId))).get("lines").get(0).get("id").stringValue());
        UUID freeInvoiceId = UUID.fromString(body(postJson(SALES_INVOICES, key(), """
                {"organizationId":"%s","branchId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-23T09:00:00Z",
                 "lines":[{"deliveryLineId":"%s","quantity":2}]}
                """.formatted(organization, branch, customer, deliveryLineId))).get("id").stringValue());

        MvcResult own = pay(customer, new BigDecimal("1.0000"), freeInvoiceId);
        assertThat(own.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(own).get("code").stringValue()).isEqualTo("SALES.PAID_DOCUMENT_NOT_PAYABLE");

        MvcResult stranger = pay(otherCustomer, new BigDecimal("1.0000"), freeInvoiceId);
        assertThat(stranger.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(stranger).get("code").stringValue()).isEqualTo("SALES.PAID_DOCUMENT_NOT_FOUND");
    }
}
