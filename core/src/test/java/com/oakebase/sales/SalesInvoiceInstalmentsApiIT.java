package com.oakebase.sales;

import com.oakebase.accounting.api.query.OpenItemQuery;
import com.oakebase.accounting.api.type.PartyType;
import com.oakebase.accounting.api.view.AgingView;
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
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Sales invoices that fall due in instalments, on the customer's net days, or not at all (core plan 43, X3e) - over HTTP, with
 * real invoices made by the order -> delivery -> invoice chain (each 10 @ 70 = 700). Terms by HTTP, the rest raw SQL.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("sales invoices: due dates and instalments")
class SalesInvoiceInstalmentsApiIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private OpenItemQuery openItems;

    private String bearer;
    private UUID organization;
    private UUID location;
    private UUID baseUom;
    private UUID product;
    private UUID customer;
    private UUID arAccount;

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("INSERT INTO organization.organization (code, name) VALUES (?, 'Terms Co') RETURNING id",
                UUID.class, UniqueCode.of("SI"));
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        location = TestIdentities.locationOf(jdbc, "STORE", organization, UniqueCode.of("BR"), "HQ", null, false);
        baseUom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id", UUID.class, UniqueCode.of("L"));
        product = jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Milk', ?) RETURNING id",
                UUID.class, organization, UniqueCode.of("MILK"), baseUom);
        jdbc.update("INSERT INTO inventory.stock_balance (location_id, product_id, quantity_on_hand, avg_unit_cost) VALUES (?, ?, 100000, 50.0000)",
                location, product);
        customer = newCustomer(null);
        account("5000", "COGS", "EXPENSE", "DEBIT", "COGS");
        account("1300", "Inventory", "ASSET", "DEBIT", "INVENTORY");
        arAccount = account("1100", "Accounts Receivable", "ASSET", "DEBIT", "AR_CONTROL");
        account("4000", "Sales Revenue", "INCOME", "CREDIT", "SALES_REVENUE");
        account("1010", "Cash", "ASSET", "DEBIT", "CASH");
        UUID fiscalYear = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, '2026-2027', DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, organization);
        jdbc.update("INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on) VALUES (?, 1, DATE '2026-07-01', DATE '2027-06-30')",
                fiscalYear);
    }

    private UUID newCustomer(Integer netDays) {
        return jdbc.queryForObject("INSERT INTO customer.customer (organization_id, code, name, payment_terms_days) VALUES (?, ?, 'Shop', ?) RETURNING id",
                UUID.class, organization, UniqueCode.of("CUST"), netDays);
    }

    private UUID account(String code, String name, String type, String normal, String role) {
        return jdbc.queryForObject("""
                INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, role)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, organization, code, name, type, normal, role);
    }

    // ---------------------------------------------------------------- helpers

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private MvcResult send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer)).andReturn();
    }

    private MvcResult postJson(String path, String content) throws Exception {
        return send(post(path).contentType(MediaType.APPLICATION_JSON).content(content).header("Idempotency-Key", UUID.randomUUID().toString()));
    }

    private UUID paymentTerm(String code, String lines) throws Exception {
        MvcResult made = postJson("/api/v1/payment-terms", """
                {"organizationId":"%s","code":"%s","name":"Term %s","lines":%s}
                """.formatted(organization, UniqueCode.of(code), code, lines));
        assertThat(made.getResponse().getStatus()).as(made.getResponse().getContentAsString()).isEqualTo(201);
        return UUID.fromString(body(made).get("id").stringValue());
    }

    /** A delivered sale of 10 @ 70 to {@code to}: the delivery line to bill. */
    private String deliveredLine(UUID to) throws Exception {
        JsonNode order = body(postJson("/api/v1/sales-orders", """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":10,"unitPrice":70.0000}]}
                """.formatted(organization, location, to, product, baseUom)));
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        send(post("/api/v1/sales-orders/" + orderId + "/confirm").header("Idempotency-Key", UUID.randomUUID().toString()));
        JsonNode delivery = body(postJson("/api/v1/deliveries", """
                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z","lines":[{"salesOrderLineId":"%s","quantity":10}]}
                """.formatted(orderId, order.get("lines").get(0).get("id").stringValue())));
        return delivery.get("lines").get(0).get("id").stringValue();
    }

    /** Bills the delivery line at the given instant; {@code extra} is more request JSON (a payment term) or empty. */
    private MvcResult bill(UUID to, String at, String extra) throws Exception {
        return postJson("/api/v1/sales-invoices", """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"%s",
                 "lines":[{"deliveryLineId":"%s","quantity":10,"unitPrice":70.0000}]%s}
                """.formatted(organization, location, to, at, deliveredLine(to), extra.isEmpty() ? "" : "," + extra));
    }

    private static String termJson(UUID term) {
        return "\"paymentTermId\":\"" + term + "\"";
    }

    private static String code(JsonNode problem) {
        return problem.get("code").stringValue();
    }

    private List<String> receivableLines(String invoiceId) {
        return jdbc.queryForList("""
                SELECT coalesce(l.due_on::text, 'none') || ' ' || l.debit FROM accounting.journal_line l
                JOIN accounting.journal_entry e ON e.id = l.journal_entry_id
                WHERE e.source_doc_type = 'SALES_INVOICE' AND e.source_doc_id = ?::uuid AND l.account_id = ? ORDER BY l.line_no""",
                String.class, invoiceId, arAccount);
    }

    // ---------------------------------------------------------------- tests

    @Test
    @DisplayName("an invoice paid by 'half now, half in 30 days' has two receivable lines with their dates, counted from the invoice's date in the organization's own zone; a part payment settles the earliest first; the aging reads the dates")
    void instalments() throws Exception {
        UUID term = paymentTerm("HALF30", "[{\"percent\":50,\"days\":0},{\"percent\":50,\"days\":30}]");

        // 20:30 UTC on 22 September is 02:30 on 23 September in Dhaka
        MvcResult made = bill(customer, "2026-09-22T20:30:00Z", termJson(term));

        assertThat(made.getResponse().getStatus()).as(made.getResponse().getContentAsString()).isEqualTo(201);
        JsonNode invoice = body(made);
        assertThat(invoice.get("instalments")).hasSize(2);
        assertThat(invoice.get("instalments").get(0).get("dueOn").stringValue()).as("the business day, not the UTC one").isEqualTo("2026-09-23");
        assertThat(invoice.get("instalments").get(0).get("amount").asDecimal()).isEqualByComparingTo("350");
        assertThat(invoice.get("instalments").get(1).get("dueOn").stringValue()).isEqualTo("2026-10-23");
        assertThat(invoice.get("instalments").get(1).get("amount").asDecimal()).isEqualByComparingTo("350");
        String invoiceId = invoice.get("id").stringValue();
        assertThat(receivableLines(invoiceId)).containsExactly("2026-09-23 350.0000", "2026-10-23 350.0000");

        MvcResult paid = postJson("/api/v1/customer-receipts", """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","amount":400,"paymentMethod":"CASH",
                 "occurredAt":"2026-09-25T09:00:00Z","paidDocumentType":"SALES_INVOICE","paidDocumentId":"%s"}
                """.formatted(organization, location, customer, invoiceId));
        assertThat(paid.getResponse().getStatus()).isEqualTo(201);

        JsonNode items = body(send(get("/api/v1/customers/" + customer + "/open-items").param("organizationId", organization.toString())));
        assertThat(items.get("items")).as("the first instalment is settled, and 50 of the second").hasSize(1);
        assertThat(items.get("items").get(0).get("dueOn").stringValue()).isEqualTo("2026-10-23");
        assertThat(items.get("items").get(0).get("open").asDecimal()).isEqualByComparingTo("300");

        AgingView aging = openItems.aging(organization, PartyType.CUSTOMER, LocalDate.of(2026, 11, 30));
        assertThat(aging.rows()).hasSize(1);
        assertThat(aging.rows().getFirst().buckets()).as("38 days past due: the 31-60 column")
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("300"), BigDecimal.ZERO, BigDecimal.ZERO);
        assertThat(body(send(get("/api/v1/sales-invoices/" + invoiceId))).get("instalments")).as("a read shows the same dates").hasSize(2);
    }

    @Test
    @DisplayName("with no term, the customer's own net days make one instalment; the term, when given, wins over them")
    void netDaysAndPrecedence() throws Exception {
        UUID slow = newCustomer(15);

        JsonNode byNetDays = body(bill(slow, "2026-09-23T09:00:00Z", ""));
        assertThat(byNetDays.get("instalments")).hasSize(1);
        assertThat(byNetDays.get("instalments").get(0).get("dueOn").stringValue()).isEqualTo("2026-10-08");
        assertThat(byNetDays.get("instalments").get(0).get("amount").asDecimal()).isEqualByComparingTo("700");
        assertThat(receivableLines(byNetDays.get("id").stringValue())).containsExactly("2026-10-08 700.0000");

        UUID term = paymentTerm("NET60", "[{\"percent\":100,\"days\":60}]");
        JsonNode byTerm = body(bill(slow, "2026-09-23T09:00:00Z", termJson(term)));
        assertThat(byTerm.get("instalments").get(0).get("dueOn").stringValue()).as("the term, not the customer's 15 days").isEqualTo("2026-11-22");
    }

    @Test
    @DisplayName("with neither a term nor net days an invoice has no due date, exactly as it always had none")
    void noDueDate() throws Exception {
        JsonNode invoice = body(bill(customer, "2026-09-23T09:00:00Z", ""));

        assertThat(invoice.get("instalments")).isEmpty();
        assertThat(receivableLines(invoice.get("id").stringValue())).containsExactly("none 700.0000");
    }

    @Test
    @DisplayName("an archived term, a term of another organization and a term that does not exist are refused - the last two with the same answer - and the invoice is not made")
    void refusals() throws Exception {
        UUID archived = paymentTerm("OLD", "[{\"percent\":100,\"days\":10}]");
        send(post("/api/v1/payment-terms/" + archived + "/archive"));
        UUID otherOrganization = TestIdentities.organization(jdbc, "SIX");
        UUID theirs = jdbc.queryForObject("INSERT INTO accounting.payment_term (organization_id, code, name) VALUES (?, 'THEIRS', 'Theirs') RETURNING id",
                UUID.class, otherOrganization);
        jdbc.update("INSERT INTO accounting.payment_term_line (payment_term_id, line_no, percent, days) VALUES (?, 0, 100, 5)", theirs);
        int invoices = jdbc.queryForObject("SELECT count(*) FROM sales.sales_invoice WHERE organization_id = ?", Integer.class, organization);

        MvcResult old = bill(customer, "2026-09-23T09:00:00Z", termJson(archived));
        assertThat(old.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(body(old))).isEqualTo("ACCOUNTING.PAYMENT_TERM_ARCHIVED");
        for (UUID missing : List.of(theirs, UUID.randomUUID())) {
            MvcResult refused = bill(customer, "2026-09-23T09:00:00Z", termJson(missing));
            assertThat(refused.getResponse().getStatus()).isEqualTo(404);
            assertThat(code(body(refused))).isEqualTo("ACCOUNTING.PAYMENT_TERM_NOT_FOUND");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales.sales_invoice WHERE organization_id = ?", Integer.class, organization))
                .isEqualTo(invoices);
    }
}
