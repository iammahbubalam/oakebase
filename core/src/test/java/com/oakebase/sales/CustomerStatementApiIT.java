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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * HTTP vertical slice for plan 14's customer statement endpoint — shows every sale and receipt for
 * a customer, chronological, and proves rule 16: a customer id from another organization is
 * indistinguishable from a nonexistent one.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("customer statement API")
class CustomerStatementApiIT extends AbstractIntegrationTest {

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

    private String bearer;
    private UUID organization;
    private UUID branch;
    private UUID warehouse;
    private UUID baseUom;
    private UUID product;
    private UUID customer;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Dairy Co') RETURNING id
                """, UUID.class, unique("CS"));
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

        account("5000", "COGS", "EXPENSE", "DEBIT", "COGS");
        account("1300", "Inventory", "ASSET", "DEBIT", "INVENTORY");
        account("1100", "Accounts Receivable", "ASSET", "DEBIT", "AR_CONTROL");
        account("4000", "Sales Revenue", "INCOME", "CREDIT", "SALES_REVENUE");
        account("1010", "Cash", "ASSET", "DEBIT", "CASH");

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
    @DisplayName("shows the sale and the receipt that settled it, chronological, with the correct "
            + "running outstanding")
    void showsSaleAndReceiptChronologically() throws Exception {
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
        UUID deliveryLineId = UUID.fromString(body(deliveryResult).get("lines").get(0).get("id").stringValue());

        MvcResult invoiceResult = postJson(SALES_INVOICES, key(), """
                {"organizationId":"%s","branchId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-23T09:00:00Z",
                 "lines":[{"deliveryLineId":"%s","quantity":10,"unitPrice":70.0000}]}
                """.formatted(organization, branch, customer, deliveryLineId));
        UUID invoiceId = UUID.fromString(body(invoiceResult).get("id").stringValue());

        postJson(CUSTOMER_RECEIPTS, key(), """
                {"organizationId":"%s","branchId":"%s","customerId":"%s","amount":300.0000,
                 "paymentMethod":"CASH","occurredAt":"2026-09-25T09:00:00Z",
                 "paidDocumentType":"SALES_INVOICE","paidDocumentId":"%s"}
                """.formatted(organization, branch, customer, invoiceId));

        MvcResult statement = perform(get("/api/v1/customers/" + customer + "/statement")
                        .param("organizationId", organization.toString()))
                .andReturn();
        assertThat(statement.getResponse().getStatus()).isEqualTo(200);
        JsonNode lines = body(statement);
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0).get("documentType").stringValue()).isEqualTo("SALES_INVOICE");
        assertThat(lines.get(0).get("amountOutstanding").asDecimal()).isEqualByComparingTo("400.0000");
        assertThat(lines.get(1).get("documentType").stringValue()).isEqualTo("RECEIPT");
        assertThat(lines.get(1).get("settledDocumentType").stringValue()).isEqualTo("SALES_INVOICE");
        assertThat(lines.get(0).get("runningBalance").asDecimal()).isEqualByComparingTo("700.0000");
        assertThat(lines.get(1).get("runningBalance").asDecimal()).isEqualByComparingTo("400.0000");

        // A window after the sale still opens at what was owed before it: 700 - 300 = 400.
        MvcResult late = perform(get("/api/v1/customers/" + customer + "/statement")
                        .param("organizationId", organization.toString())
                        .param("from", "2026-09-24T00:00:00Z"))
                .andReturn();
        JsonNode window = body(late);
        assertThat(window).hasSize(1);
        assertThat(window.get(0).get("documentType").stringValue()).isEqualTo("RECEIPT");
        assertThat(window.get(0).get("runningBalance").asDecimal()).isEqualByComparingTo("400.0000");
    }

    @Test
    @DisplayName("a customer id from another organization is refused the same way a fake one is (rule 16)")
    void crossOrganizationCustomerIsRefused() throws Exception {
        UUID otherOrganization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Other Co') RETURNING id
                """, UUID.class, unique("OTH"));
        UUID otherCustomer = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Foreign Shop')
                RETURNING id
                """, UUID.class, otherOrganization, unique("FCUST"));

        MvcResult foreign = perform(get("/api/v1/customers/" + otherCustomer + "/statement")
                        .param("organizationId", organization.toString()))
                .andReturn();
        assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(foreign).get("code").stringValue()).isEqualTo("SALES.CUSTOMER_NOT_FOUND");

        // The "same way a fake one is" half of this test's own name — module-auditor: the original
        // version of this test only asserted the foreign-customer call, never a fake id, so the
        // comparison the @DisplayName claims was never actually checked.
        MvcResult fake = perform(get("/api/v1/customers/" + UUID.randomUUID() + "/statement")
                        .param("organizationId", organization.toString()))
                .andReturn();
        assertThat(fake.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(fake).get("code").stringValue()).isEqualTo("SALES.CUSTOMER_NOT_FOUND");
    }
}
