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
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Test 9 — this phase's own stated exit criterion (plan 14, {@code docs/core/PROGRESS.md}'s Phase
 * 5 checklist): a full purchase→sale cycle in one organization, stock in via {@code purchasing},
 * stock out via {@code sales}, AP and AR both fully settled, trial balance zero throughout. Neither
 * module has ever been proven correct <em>together</em> before this — every other integration test
 * in both modules exercises one module's own document chain in isolation.
 *
 * <p>Deliberately the simplest possible product shape (one base UoM, no case conversion, no batch
 * tracking, no VAT) — the arithmetic and cross-module wiring are what this test exists to prove,
 * not any one module's own already-covered edge cases.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("purchase-to-sale end-to-end (test 9)")
class PurchaseToSaleEndToEndIT extends AbstractIntegrationTest {

    private static final String PURCHASE_ORDERS = "/api/v1/purchase-orders";
    private static final String GOODS_RECEIPTS = "/api/v1/goods-receipts";
    private static final String SUPPLIER_INVOICES = "/api/v1/supplier-invoices";
    private static final String SUPPLIER_PAYMENTS = "/api/v1/supplier-payments";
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
    private UUID location;
    private UUID shopUnit;
    private UUID stockLocationUnit;
    private UUID stockLocation;
    private UUID baseUom;
    private UUID product;
    private UUID supplier;
    private UUID customer;
    private UUID inventoryAccount;
    private UUID grniAccount;
    private UUID apAccount;
    private UUID cogsAccount;
    private UUID arAccount;
    private UUID revenueAccount;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Dairy Co') RETURNING id
                """, UUID.class, unique("E2E"));
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));

        // Each place is run by its own org unit, so the tags this cycle leaves can be told apart (core plan 25).
        shopUnit = TestIdentities.orgUnit(jdbc, organization, "SHOPS", null);
        stockLocationUnit = TestIdentities.orgUnit(jdbc, organization, "SUPPLY", null);
        location = TestIdentities.locationOf(jdbc, "STORE", organization, unique("BR"), "HQ", null, false);
        jdbc.update("UPDATE organization.location SET operated_by_org_unit_id = ? WHERE id = ?", shopUnit, location);

        stockLocation = TestIdentities.locationOf(jdbc, "WAREHOUSE", organization, unique("WH"), "Main", null, false);
        jdbc.update("UPDATE organization.location SET operated_by_org_unit_id = ? WHERE id = ?", stockLocationUnit, stockLocation);

        TestIdentities.transitLocation(jdbc, organization);

        baseUom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id
                """, UUID.class, unique("L"));

        product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, organization, unique("MILK"), baseUom);

        supplier = jdbc.queryForObject("""
                INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, 'Farmer Karim')
                RETURNING id
                """, UUID.class, organization, unique("SUP"));

        customer = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop A')
                RETURNING id
                """, UUID.class, organization, unique("CUST"));

        inventoryAccount = account("1300", "Inventory", "ASSET", "DEBIT", "INVENTORY");
        grniAccount = account("2050", "GRNI", "LIABILITY", "CREDIT", "GRNI");
        apAccount = account("2000", "Accounts Payable", "LIABILITY", "CREDIT", "AP_CONTROL");
        account("1000", "Bank", "ASSET", "DEBIT", "BANK"); // the settlement account a CASH/BANK payment needs
        cogsAccount = account("5000", "COGS", "EXPENSE", "DEBIT", "COGS");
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

    @Test
    @DisplayName("stock in via purchasing, stock out via sales, AP and AR both fully settled, "
            + "trial balance zero at the end")
    void fullPurchaseToSaleCycle() throws Exception {
        // ---------------------------------------------------------------- purchase 100 @ 50, receive, bill, pay
        MvcResult poResult = postJson(PURCHASE_ORDERS, key(), """
                {"organizationId":"%s","supplierId":"%s",
                 "occurredAt":"2026-09-20T09:00:00Z","memo":"t",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":100,"unitCost":50.0000,"taxCodeId":null}]}
                """.formatted(organization, supplier, product, baseUom));
        assertThat(poResult.getResponse().getStatus()).isEqualTo(201);
        JsonNode po = body(poResult);
        UUID poId = UUID.fromString(po.get("id").stringValue());
        UUID poLineId = UUID.fromString(po.get("lines").get(0).get("id").stringValue());

        MvcResult approveResult = perform(post(PURCHASE_ORDERS + "/" + poId + "/approve")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(approveResult.getResponse().getStatus()).isEqualTo(200);

        MvcResult grnResult = postJson(GOODS_RECEIPTS, key(), """
                {"purchaseOrderId":"%s","locationId":"%s","occurredAt":"2026-09-20T11:00:00Z","memo":"t",
                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":100,"unitCost":50.0000}]}
                """.formatted(poId, stockLocation, poLineId, baseUom));
        assertThat(grnResult.getResponse().getStatus()).isEqualTo(201);
        JsonNode grn = body(grnResult);
        UUID grnLineId = UUID.fromString(grn.get("lines").get(0).get("id").stringValue());

        assertThat(jdbc.queryForObject(
                "select quantity_on_hand from inventory.stock_balance where location_id = ? and product_id = ?",
                BigDecimal.class, stockLocation, product)).isEqualByComparingTo("100");
        assertThat(ledger.accountBalance(inventoryAccount, null)).isEqualByComparingTo("5000.0000");
        assertThat(ledger.accountBalance(grniAccount, null)).isEqualByComparingTo("-5000.0000");

        // The stock location stores; only the location sells — so the goods move to the shop first (core plan 23).
        MvcResult moved = postJson("/api/v1/inventory/transfers", key(), """
                {"productId":"%s","quantity":100,"fromLocationId":"%s","toLocationId":"%s"}
                """.formatted(product, stockLocation, location));
        assertThat(moved.getResponse().getStatus()).as(moved.getResponse().getContentAsString()).isEqualTo(201);
        assertThat(ledger.accountBalance(inventoryAccount, null)).as("a move changes where, not how much")
                .isEqualByComparingTo("5000.0000");

        MvcResult supplierInvoiceResult = postJson(SUPPLIER_INVOICES, key(), """
                {"organizationId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                 "invoiceDate":"2026-09-20","dueDate":"2026-10-20","occurredAt":"2026-09-20T12:00:00Z","memo":"t",
                 "lines":[{"goodsReceiptLineId":"%s","quantity":100,"unitCost":50.0000,"taxCodeId":null}]}
                """.formatted(organization, supplier, unique("BILL"), grnLineId));
        assertThat(supplierInvoiceResult.getResponse().getStatus()).isEqualTo(201);
        UUID supplierInvoiceId = UUID.fromString(body(supplierInvoiceResult).get("id").stringValue());

        assertThat(ledger.accountBalance(grniAccount, null)).isEqualByComparingTo("0.0000");
        assertThat(ledger.accountBalance(apAccount, null)).isEqualByComparingTo("-5000.0000");

        MvcResult supplierPaymentResult = postJson(SUPPLIER_PAYMENTS, key(), """
                {"organizationId":"%s","supplierId":"%s","amount":5000.0000,
                 "paymentMethod":"BANK_TRANSFER","occurredAt":"2026-09-21T09:00:00Z",
                 "paidDocumentType":"SUPPLIER_INVOICE","paidDocumentId":"%s"}
                """.formatted(organization, supplier, supplierInvoiceId));
        assertThat(supplierPaymentResult.getResponse().getStatus()).isEqualTo(201);

        assertThat(ledger.accountBalance(apAccount, null)).isEqualByComparingTo("0.0000");

        // ---------------------------------------------------------------- sell 60 @ 90, deliver, bill, collect
        MvcResult soResult = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":60,"unitPrice":90.0000}]}
                """.formatted(organization, location, customer, product, baseUom));
        assertThat(soResult.getResponse().getStatus()).isEqualTo(201);
        JsonNode so = body(soResult);
        UUID soId = UUID.fromString(so.get("id").stringValue());
        UUID soLineId = UUID.fromString(so.get("lines").get(0).get("id").stringValue());

        MvcResult confirmResult = perform(post(SALES_ORDERS + "/" + soId + "/confirm")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(confirmResult.getResponse().getStatus()).isEqualTo(200);

        MvcResult deliveryResult = postJson(DELIVERIES, key(), """
                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z","memo":"t",
                 "lines":[{"salesOrderLineId":"%s","quantity":60}]}
                """.formatted(soId, soLineId));
        assertThat(deliveryResult.getResponse().getStatus()).isEqualTo(201);
        JsonNode delivery = body(deliveryResult);
        UUID deliveryLineId = UUID.fromString(delivery.get("lines").get(0).get("id").stringValue());
        // Bought at 50, so a 60-unit issue should cost exactly 3000 at the moving average.
        assertThat(delivery.get("lines").get(0).get("unitCost").asDecimal())
                .isEqualByComparingTo("50.0000");

        assertThat(jdbc.queryForObject(
                "select quantity_on_hand from inventory.stock_balance where location_id = ? and product_id = ?",
                BigDecimal.class, location, product)).isEqualByComparingTo("40");
        assertThat(ledger.accountBalance(cogsAccount, null)).isEqualByComparingTo("3000.0000");
        assertThat(ledger.accountBalance(inventoryAccount, null)).isEqualByComparingTo("2000.0000");

        MvcResult salesInvoiceResult = postJson(SALES_INVOICES, key(), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-23T09:00:00Z","memo":"t",
                 "lines":[{"deliveryLineId":"%s","quantity":60,"unitPrice":90.0000}]}
                """.formatted(organization, location, customer, deliveryLineId));
        assertThat(salesInvoiceResult.getResponse().getStatus()).isEqualTo(201);
        UUID salesInvoiceId = UUID.fromString(body(salesInvoiceResult).get("id").stringValue());

        assertThat(ledger.accountBalance(arAccount, null)).isEqualByComparingTo("5400.0000");
        assertThat(ledger.accountBalance(revenueAccount, null)).isEqualByComparingTo("-5400.0000");

        MvcResult receiptResult = postJson(CUSTOMER_RECEIPTS, key(), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","amount":5400.0000,
                 "paymentMethod":"BANK_TRANSFER","occurredAt":"2026-09-25T09:00:00Z",
                 "paidDocumentType":"SALES_INVOICE","paidDocumentId":"%s"}
                """.formatted(organization, location, customer, salesInvoiceId));
        assertThat(receiptResult.getResponse().getStatus()).isEqualTo(201);

        assertThat(ledger.accountBalance(arAccount, null)).isEqualByComparingTo("0.0000");

        // ---------------------------------------------------------------- final state, both cycles fully settled
        assertThat(ledger.accountBalance(apAccount, null)).isEqualByComparingTo("0.0000");
        assertThat(ledger.accountBalance(grniAccount, null)).isEqualByComparingTo("0.0000");
        assertThat(ledger.accountBalance(arAccount, null)).isEqualByComparingTo("0.0000");
        // 100 in at 50 - 60 out at 50 = 40 units still on hand, worth 2000.
        assertThat(ledger.accountBalance(inventoryAccount, null)).isEqualByComparingTo("2000.0000");
        assertThat(jdbc.queryForObject(
                "select quantity_on_hand from inventory.stock_balance where location_id = ? and product_id = ?",
                BigDecimal.class, location, product)).isEqualByComparingTo("40");

        assertThat(ledger.trialBalance(organization, null, null).stream()
                        .map(row -> row.net()).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("0");

        // ---------------------------------------------------------------- tenth test: stock value == GL inventory
        // The immutable stock ledger's signed total_cost, over every movement of the company (receipt, transfer legs,
        // issue), must equal the Inventory account - it also catches any movement a module forgot to post.
        assertThat(jdbc.queryForObject("""
                SELECT coalesce(sum(m.total_cost), 0) FROM inventory.stock_movement m
                JOIN organization.location l ON l.id = m.location_id WHERE l.organization_id = ?
                """, BigDecimal.class, organization))
                .as("sum of the stock ledger's value")
                .isEqualByComparingTo(ledger.accountBalance(inventoryAccount, null));

        // ---------------------------------------------------------------- tags: where and who, on every fact (rule 19)
        // Goods came in at the stock location, the sale happened at the shop; documents with no place carry none.
        assertThat(tagsOf("GRN")).containsExactly(stockLocation + "/" + stockLocationUnit);
        assertThat(tagsOf("DELIVERY")).containsExactly(location + "/" + shopUnit);
        assertThat(tagsOf("SALES_INVOICE")).containsExactly(location + "/" + shopUnit);
        assertThat(tagsOf("RECEIPT")).containsExactly(location + "/" + shopUnit);
        assertThat(tagsOf("SUPPLIER_INVOICE")).containsExactly("null/null");
        assertThat(tagsOf("PAYMENT")).containsExactly("null/null");
        // Documents carry the same stamp as their ledger lines.
        for (String table : new String[] {"sales.sales_order", "sales.delivery", "sales.sales_invoice", "sales.customer_receipt"}) {
            assertThat(jdbc.queryForList("SELECT DISTINCT org_unit_id FROM " + table + " WHERE organization_id = ?",
                    UUID.class, organization)).as(table).containsExactly(shopUnit);
        }
        assertThat(jdbc.queryForList("SELECT DISTINCT org_unit_id FROM purchasing.goods_receipt WHERE organization_id = ?",
                UUID.class, organization)).containsExactly(stockLocationUnit);
        // Stock movements: the stock location's side says "supply", the shop's side says "shops" - including the transfer.
        assertThat(jdbc.queryForList("SELECT DISTINCT org_unit_id FROM inventory.stock_movement WHERE location_id = ?",
                UUID.class, stockLocation)).containsExactly(stockLocationUnit);
        assertThat(jdbc.queryForList("SELECT DISTINCT org_unit_id FROM inventory.stock_movement WHERE location_id = ?",
                UUID.class, location)).containsExactly(shopUnit);
        // And the point of carrying them: income by org unit is one GROUP BY on the journal lines.
        assertThat(jdbc.queryForObject("""
                SELECT coalesce(sum(l.credit - l.debit), 0) FROM accounting.journal_line l
                JOIN accounting.account a ON a.id = l.account_id
                JOIN accounting.journal_entry e ON e.id = l.journal_entry_id
                WHERE e.organization_id = ? AND a.account_type = 'INCOME' AND l.org_unit_id = ?
                """, BigDecimal.class, organization, shopUnit)).isEqualByComparingTo("5400.0000");
    }

    /** Each distinct {@code location/orgUnit} pair on the lines of entries of this source document type. */
    private List<String> tagsOf(String sourceDocType) {
        return jdbc.queryForList("""
                SELECT DISTINCT coalesce(l.location_id::text, 'null') || '/' || coalesce(l.org_unit_id::text, 'null')
                FROM accounting.journal_entry e JOIN accounting.journal_line l ON l.journal_entry_id = e.id
                WHERE e.organization_id = ? AND e.source_doc_type = ? AND e.reversal_of_id IS NULL
                """, String.class, organization, sourceDocType);
    }
}
