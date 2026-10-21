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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * The golden journal of the sales postings (core plan 43, X1c): one order delivered and invoiced in two products, then
 * paid in cash and by bank transfer, with the whole journal read back from raw SQL as text and compared verbatim. It was
 * recorded from the code as it stood <em>before</em> the sales sites were moved onto account determination, and it must
 * stay green unchanged: an organization with no posting rule gets exactly the journals it always got - one cost line, one
 * revenue line, the same settlement accounts, tags, descriptions and order.
 *
 * <p>If this test ever needs its expectation edited, the books changed - say so in the commit, not just here.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("sales postings: the golden journal")
class SalesPostingGoldenIT extends AbstractIntegrationTest {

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
    private UUID unit;
    private UUID shop;
    private UUID litre;
    private UUID milk;
    private UUID ghee;
    private UUID customer;

    @BeforeEach
    void seed() {
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        org = TestIdentities.organization(jdbc, "SGL");
        TestIdentities.withBooks(jdbc, org);
        TestIdentities.transitLocation(jdbc, org);
        for (String[] account : new String[][]{
                {"5000", "COGS", "EXPENSE", "DEBIT", "COGS"}, {"1100", "AR", "ASSET", "DEBIT", "AR_CONTROL"},
                {"4000", "Sales", "INCOME", "CREDIT", "SALES_REVENUE"}, {"1110", "Cash", "ASSET", "DEBIT", "CASH"},
                {"1120", "Bank", "ASSET", "DEBIT", "BANK"}}) {
            jdbc.update("INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, role) VALUES (?, ?, ?, ?, ?, ?)",
                    org, account[0], account[1], account[2], account[3], account[4]);
        }
        unit = TestIdentities.orgUnit(jdbc, org, "U", null);
        shop = TestIdentities.location(jdbc, org, "SH", null, unit, "STORE", "HOLD_STOCK", "SELL", "RECEIVE");
        litre = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id", UUID.class, UniqueCode.of("L"));
        milk = product("MILK");
        ghee = product("GHEE");
        jdbc.update("INSERT INTO inventory.stock_balance (location_id, product_id, quantity_on_hand, avg_unit_cost) VALUES (?, ?, 1000, 50.0000)", shop, milk);
        jdbc.update("INSERT INTO inventory.stock_balance (location_id, product_id, quantity_on_hand, avg_unit_cost) VALUES (?, ?, 1000, 300.0000)", shop, ghee);
        customer = jdbc.queryForObject("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop A') RETURNING id",
                UUID.class, org, UniqueCode.of("CU"));
    }

    private UUID product(String code) {
        return jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, ?, ?) RETURNING id",
                UUID.class, org, UniqueCode.of(code), code, litre);
    }

    @Test
    @DisplayName("order -> delivery -> invoice -> cash receipt -> bank receipt posts exactly this journal")
    void wholeChain() throws Exception {
        String now = Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString();
        JsonNode order = json.readTree(send("/api/v1/sales-orders", """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":10,"unitPrice":70},
                          {"productId":"%s","uomId":"%s","quantity":2,"unitPrice":450}]}"""
                .formatted(org, shop, customer, now, milk, litre, ghee, litre)));
        String orderId = order.get("id").stringValue();
        JsonNode confirmed = json.readTree(send("/api/v1/sales-orders/" + orderId + "/confirm", null));
        String milkLine = confirmed.get("lines").get(0).get("id").stringValue();
        String gheeLine = confirmed.get("lines").get(1).get("id").stringValue();
        JsonNode delivery = json.readTree(send("/api/v1/deliveries", """
                {"salesOrderId":"%s","occurredAt":"%s","memo":"t",
                 "lines":[{"salesOrderLineId":"%s","quantity":10},{"salesOrderLineId":"%s","quantity":2}]}"""
                .formatted(orderId, now, milkLine, gheeLine)));
        String milkDelivery = delivery.get("lines").get(0).get("id").stringValue();
        String gheeDelivery = delivery.get("lines").get(1).get("id").stringValue();
        JsonNode invoice = json.readTree(send("/api/v1/sales-invoices", """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"%s","memo":"t",
                 "lines":[{"deliveryLineId":"%s","quantity":10,"unitPrice":70},{"deliveryLineId":"%s","quantity":2,"unitPrice":450}]}"""
                .formatted(org, shop, customer, now, milkDelivery, gheeDelivery)));
        String invoiceId = invoice.get("id").stringValue();
        receipt("CASH", 600, invoiceId, now);
        receipt("BANK_TRANSFER", 1000, invoiceId, now);

        assertThat(journal()).containsExactlyElementsOf(WHOLE_CHAIN);
    }

    // ------------------------------------------------------------------ the recorded journal

    private static final List<String> WHOLE_CHAIN = List.of(
            "DELIVERY | Delivery DLV-000001 | COGS D1100.0000 C0.0000 | shop=true unit=true customer=false | Delivery DLV-000001",
            "DELIVERY | Delivery DLV-000001 | INVENTORY D0.0000 C1100.0000 | shop=true unit=true customer=false | Delivery DLV-000001",
            "SALES_INVOICE | Sales invoice SINV-000001 | AR_CONTROL D1600.0000 C0.0000 | shop=true unit=true customer=true | Sales invoice SINV-000001",
            "SALES_INVOICE | Sales invoice SINV-000001 | SALES_REVENUE D0.0000 C1600.0000 | shop=true unit=true customer=false | Sales invoice SINV-000001",
            "RECEIPT | Receipt RCT-000001 | CASH D600.0000 C0.0000 | shop=true unit=true customer=false | Receipt RCT-000001",
            "RECEIPT | Receipt RCT-000001 | AR_CONTROL D0.0000 C600.0000 | shop=true unit=true customer=true | Receipt RCT-000001",
            "RECEIPT | Receipt RCT-000002 | BANK D1000.0000 C0.0000 | shop=true unit=true customer=false | Receipt RCT-000002",
            "RECEIPT | Receipt RCT-000002 | AR_CONTROL D0.0000 C1000.0000 | shop=true unit=true customer=true | Receipt RCT-000002");

    // ------------------------------------------------------------------ helpers

    private void receipt(String method, int amount, String invoiceId, String when) throws Exception {
        send("/api/v1/customer-receipts", """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","amount":%s,"paymentMethod":"%s","occurredAt":"%s",
                 "paidDocumentType":"SALES_INVOICE","paidDocumentId":"%s"}"""
                .formatted(org, shop, customer, amount, method, when, invoiceId));
    }

    /** The organization's whole journal as text, in posting order. */
    private List<String> journal() {
        return jdbc.queryForList("""
                SELECT e.source_doc_type || ' | ' || coalesce(e.memo, '-') || ' | ' || coalesce(a.role, a.code) || ' D' || l.debit || ' C' || l.credit
                       || ' | shop=' || (l.location_id = ?) || ' unit=' || (l.org_unit_id = ?) || ' customer=' || (l.customer_id IS NOT NULL)
                       || coalesce(' | ' || l.description, '') AS line
                FROM accounting.journal_entry e
                JOIN accounting.journal_line l ON l.journal_entry_id = e.id
                JOIN accounting.account a ON a.id = l.account_id
                WHERE e.organization_id = ?
                ORDER BY e.created_at, e.id, l.line_no
                """, String.class, shop, unit, org);
    }

    private String send(String path, String body) throws Exception {
        var request = post(path).header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON);
        MvcResult result = mvc.perform(body == null ? request : request.content(body)).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isLessThan(300);
        return result.getResponse().getContentAsString();
    }
}
