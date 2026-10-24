package com.oakebase.purchasing;

import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * HTTP vertical slice for the whole purchasing module — the full document chain
 * (PurchaseOrder → GoodsReceipt → SupplierInvoice → SupplierPayment) plus DirectPurchase, exercised
 * through {@code /api/v1} exactly as a real caller would. Fixtures (organization, location,
 * stock location, product, UoM conversion, suppliers, chart of accounts, tax code, fiscal year) are raw
 * SQL, never built through a service, for the same reason {@code PublishedApiIT}s across this
 * codebase do it that way.
 *
 * <p>The product's base unit is a generic {@code PC} (piece); every order/receipt/invoice line here
 * is placed in a {@code CASE} of 12 — the exact shape the design review's CRITICAL finding was
 * about (quantity and cost must move in opposite directions across a conversion, never independently).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("purchasing API")
class PurchasingApiIT extends AbstractIntegrationTest {

    private static final String PURCHASE_ORDERS = "/api/v1/purchase-orders";
    private static final String GOODS_RECEIPTS = "/api/v1/goods-receipts";
    private static final String SUPPLIER_INVOICES = "/api/v1/supplier-invoices";
    private static final String SUPPLIER_PAYMENTS = "/api/v1/supplier-payments";
    private static final String DIRECT_PURCHASES = "/api/v1/direct-purchases";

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
    @Autowired
    private io.micrometer.core.instrument.MeterRegistry meterRegistry;
    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private String bearer;
    private UUID organization;
    private UUID location;
    private UUID stockLocation;
    private UUID baseUom;
    private UUID caseUom;
    private UUID product;
    private UUID vatSupplier;
    private UUID noBinSupplier;
    private UUID taxCode;
    private UUID inventoryAccount;
    private UUID grniAccount;
    private UUID apControlAccount;
    private UUID bankAccount;
    private UUID cashAccount;
    private UUID vatInputAccount;
    private UUID fiscalPeriod;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void seed() {
        // A fresh organization per test, not TestIdentities.MAIN_ORGANIZATION — this fixture creates
        // account codes, a supplier BIN and a fiscal year that must not collide across test methods
        // sharing the one seeded organization. SUPER_ADMIN is a platform-wide bypass regardless of
        // which organization its own (required, non-empty) scope assignment names — see
        // AccountingPostingIT's identical shape for the precedent this mirrors.
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Dairy Co') RETURNING id
                """, UUID.class, unique("PO"));
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));

        location = TestIdentities.locationOf(jdbc, "STORE", organization, unique("BR"), "HQ", null, false);

        stockLocation = TestIdentities.locationOf(jdbc, "WAREHOUSE", organization, unique("WH"), "Main", null, false);

        baseUom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Piece') RETURNING id
                """, UUID.class, unique("PC"));

        caseUom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Case of 12') RETURNING id
                """, UUID.class, unique("CS"));

        product = jdbc.queryForObject("""
                INSERT INTO catalog.product
                    (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days)
                VALUES (?, ?, 'Ghee 1kg', ?, true, 30) RETURNING id
                """, UUID.class, organization, unique("GHE"), baseUom);

        jdbc.update("""
                INSERT INTO catalog.uom_conversion (product_id, from_uom_id, to_uom_id, factor)
                VALUES (?, ?, ?, 12)
                """, product, caseUom, baseUom);

        vatSupplier = jdbc.queryForObject("""
                INSERT INTO supplier.supplier (organization_id, code, name, bin, payment_terms_days)
                VALUES (?, ?, 'Registered Dairy Co', ?, 30) RETURNING id
                """, UUID.class, organization, unique("SUP"), unique("BIN"));

        noBinSupplier = jdbc.queryForObject("""
                INSERT INTO supplier.supplier (organization_id, code, name, supplier_kind)
                VALUES (?, ?, 'Farmer Karim', 'INDIVIDUAL') RETURNING id
                """, UUID.class, organization, unique("FARM"));

        inventoryAccount = account("1300", "Inventory", "ASSET", "DEBIT", "INVENTORY");
        grniAccount = account("2050", "GRNI", "LIABILITY", "CREDIT", "GRNI");
        apControlAccount = account("2000", "Accounts Payable", "LIABILITY", "CREDIT", "AP_CONTROL");
        bankAccount = account("1000", "Bank", "ASSET", "DEBIT", "BANK");
        cashAccount = account("1010", "Cash", "ASSET", "DEBIT", "CASH");
        vatInputAccount = account("1400", "VAT Input", "ASSET", "DEBIT", "VAT_INPUT");

        taxCode = jdbc.queryForObject("""
                INSERT INTO catalog.tax_code (code, name, rate, input_account_id)
                VALUES (?, 'VAT 15%', 15.00, ?) RETURNING id
                """, UUID.class, unique("VAT"), vatInputAccount);

        UUID fiscalYear = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, '2026-2027', DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, organization);
        fiscalPeriod = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on)
                VALUES (?, 1, DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, fiscalYear);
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

    private Statistics statistics() {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        return statistics;
    }

    // ---------------------------------------------------------------- fixtures: PO → approved

    private JsonNode createPurchaseOrder(UUID supplierId, BigDecimal caseQuantity, BigDecimal unitCostPerCase,
                                        UUID lineTaxCode) throws Exception {
        MvcResult result = postJson(PURCHASE_ORDERS, key(), """
                {"organizationId":"%s","supplierId":"%s",
                 "occurredAt":"2026-09-20T10:00:00Z","memo":"t",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":%s,"unitCost":%s,%s}]}
                """.formatted(organization, supplierId, product, caseUom, caseQuantity,
                unitCostPerCase, lineTaxCode == null ? "\"taxCodeId\":null"
                        : "\"taxCodeId\":\"" + lineTaxCode + "\""));
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result);
    }

    private JsonNode approve(UUID purchaseOrderId) throws Exception {
        MvcResult result = perform(post(PURCHASE_ORDERS + "/" + purchaseOrderId + "/approve")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return body(result);
    }

    private JsonNode receive(UUID purchaseOrderId, UUID purchaseOrderLineId, BigDecimal caseQuantity,
                            BigDecimal unitCostPerCase) throws Exception {
        MvcResult result = postJson(GOODS_RECEIPTS, key(), """
                {"purchaseOrderId":"%s","locationId":"%s","occurredAt":"2026-09-20T11:00:00Z","memo":"t",
                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":%s,"unitCost":%s}]}
                """.formatted(purchaseOrderId, stockLocation, purchaseOrderLineId, caseUom, caseQuantity,
                unitCostPerCase));
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result);
    }

    private MvcResult reverseRequest(UUID receiptId, String idempotencyKey) throws Exception {
        return perform(post(GOODS_RECEIPTS + "/" + receiptId + "/reverse")
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"occurredAt":"2026-09-20T12:00:00Z"}
                                """))
                .andReturn();
    }

    // ---------------------------------------------------------------- golden path

    @Test
    @DisplayName("PO -> approve -> receive -> invoice -> pay: GRNI and AP both net to zero, trial balance zero")
    void goldenPathPurchaseToPayment() throws Exception {
        JsonNode order = createPurchaseOrder(vatSupplier, new BigDecimal("10"), new BigDecimal("1200.0000"), null);
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
        approve(orderId);

        JsonNode receipt = receive(orderId, lineId, new BigDecimal("10"), new BigDecimal("1200.0000"));
        // 10 cases * 12 = 120 base units; 1200/case / 12 = 100.0000/unit — cost moves opposite quantity.
        JsonNode receiptLine = receipt.get("lines").get(0);
        assertThat(receiptLine.get("quantity").asDecimal()).isEqualByComparingTo("120");
        assertThat(receiptLine.get("unitCost").asDecimal()).isEqualByComparingTo("100.0000");
        UUID batchId = UUID.fromString(receiptLine.get("batchId").stringValue());
        // Day-lot derivation: no batchNo was supplied.
        assertThat(jdbc.queryForObject("select batch_no from inventory.batch where id = ?",
                String.class, batchId)).startsWith("LOT-20260920");
        assertThat(jdbc.queryForObject(
                "select quantity_on_hand from inventory.stock_balance where location_id = ? and product_id = ? and batch_id = ?",
                BigDecimal.class, stockLocation, product, batchId)).isEqualByComparingTo("120");

        JsonNode order2 = body(perform(get(PURCHASE_ORDERS + "/" + orderId)).andReturn());
        assertThat(order2.get("status").stringValue()).isEqualTo("RECEIVED");

        assertThat(ledger.accountBalance(grniAccount, null)).isEqualByComparingTo("-12000.0000");
        assertThat(ledger.accountBalance(inventoryAccount, null)).isEqualByComparingTo("12000.0000");

        UUID goodsReceiptLineId = UUID.fromString(receiptLine.get("id").stringValue());
        MvcResult invoiceResult = postJson(SUPPLIER_INVOICES, key(), """
                {"organizationId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                 "invoiceDate":"2026-09-21","occurredAt":"2026-09-21T09:00:00Z","memo":"t",
                 "lines":[{"goodsReceiptLineId":"%s","quantity":120,"unitCost":100.0000,"taxCodeId":"%s"}]}
                """.formatted(organization, vatSupplier, unique("BILL"), goodsReceiptLineId, taxCode));
        assertThat(invoiceResult.getResponse().getStatus()).isEqualTo(201);
        JsonNode invoice = body(invoiceResult);
        // dueDate omitted -> derived from the supplier's own 30-day terms.
        assertThat(invoice.get("dueDate").stringValue()).isEqualTo("2026-10-21");
        assertThat(invoice.get("lines").get(0).get("taxAmount").asDecimal()).isEqualByComparingTo("1800.0000");

        // GRNI fully cleared: credited 12000 at receipt, debited 12000 by this exactly-matched invoice.
        assertThat(ledger.accountBalance(grniAccount, null)).isEqualByComparingTo("0.0000");
        assertThat(ledger.accountBalance(vatInputAccount, null)).isEqualByComparingTo("1800.0000");
        assertThat(ledger.accountBalance(apControlAccount, null)).isEqualByComparingTo("-13800.0000");
        assertThat(invoice.get("paymentStatus").stringValue()).isEqualTo("UNPAID");
        assertThat(invoice.get("amountOutstanding").asDecimal()).isEqualByComparingTo("13800.0000");

        UUID invoiceId = UUID.fromString(invoice.get("id").stringValue());
        MvcResult paymentResult = postJson(SUPPLIER_PAYMENTS, key(), """
                {"organizationId":"%s","supplierId":"%s","amount":13800.0000,
                 "paymentMethod":"BANK_TRANSFER","occurredAt":"2026-09-25T09:00:00Z","memo":"t",
                 "paidDocumentType":"SUPPLIER_INVOICE","paidDocumentId":"%s"}
                """.formatted(organization, vatSupplier, invoiceId));
        assertThat(paymentResult.getResponse().getStatus()).isEqualTo(201);

        assertThat(ledger.accountBalance(apControlAccount, null)).isEqualByComparingTo("0.0000");
        assertThat(ledger.accountBalance(bankAccount, null)).isEqualByComparingTo("-13800.0000");

        JsonNode invoiceAfterPayment = body(perform(get(SUPPLIER_INVOICES + "/" + invoiceId)).andReturn());
        assertThat(invoiceAfterPayment.get("paymentStatus").stringValue()).isEqualTo("PAID");
        assertThat(invoiceAfterPayment.get("amountOutstanding").asDecimal()).isEqualByComparingTo("0.0000");

        assertThat(ledger.trialBalance(organization, null, null).stream()
                        .map(row -> row.net()).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("direct purchase always posts Dr Inventory / Cr AP_CONTROL[supplier] for the full "
            + "amount (plan 13) — it never settles at creation; a later payment against it settles "
            + "in one or more installments until it reaches PAID")
    void directPurchaseGoldenPath() throws Exception {
        BigDecimal inventoryBefore = ledger.accountBalance(inventoryAccount, null);
        BigDecimal apBefore = ledger.accountBalance(apControlAccount, null);
        BigDecimal cashBefore = ledger.accountBalance(cashAccount, null);

        MvcResult result = postJson(DIRECT_PURCHASES, key(), """
                {"organizationId":"%s","locationId":"%s","supplierId":"%s",
                 "occurredAt":"2026-09-20T10:00:00Z","memo":"t",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":24,"unitCost":50.0000}]}
                """.formatted(organization, stockLocation, noBinSupplier, product, baseUom));
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode purchase = body(result);
        assertThat(purchase.get("lines").get(0).get("quantity").asDecimal()).isEqualByComparingTo("24");
        assertThat(purchase.get("paymentStatus").stringValue()).isEqualTo("UNPAID");
        assertThat(purchase.get("amountOutstanding").asDecimal()).isEqualByComparingTo("1200.0000");

        assertThat(ledger.accountBalance(inventoryAccount, null))
                .isEqualByComparingTo(inventoryBefore.add(new BigDecimal("1200.0000")));
        assertThat(ledger.accountBalance(apControlAccount, null))
                .isEqualByComparingTo(apBefore.subtract(new BigDecimal("1200.0000")));
        // No GRNI, no VAT ever touched by this document type.
        assertThat(ledger.accountBalance(grniAccount, null)).isEqualByComparingTo("0.0000");
        assertThat(ledger.accountBalance(vatInputAccount, null)).isEqualByComparingTo("0.0000");

        UUID purchaseId = UUID.fromString(purchase.get("id").stringValue());

        // Day 1: pay 700 of the 1200 owed — partial.
        MvcResult firstPayment = postJson(SUPPLIER_PAYMENTS, key(), """
                {"organizationId":"%s","supplierId":"%s","amount":700.0000,
                 "paymentMethod":"CASH","occurredAt":"2026-09-20T18:00:00Z",
                 "paidDocumentType":"DIRECT_PURCHASE","paidDocumentId":"%s"}
                """.formatted(organization, noBinSupplier, purchaseId));
        assertThat(firstPayment.getResponse().getStatus()).isEqualTo(201);

        JsonNode afterFirstPayment = body(perform(get(DIRECT_PURCHASES + "/" + purchaseId)).andReturn());
        assertThat(afterFirstPayment.get("paymentStatus").stringValue()).isEqualTo("PARTIALLY_PAID");
        assertThat(afterFirstPayment.get("amountOutstanding").asDecimal()).isEqualByComparingTo("500.0000");

        // Paying more than what's left is refused outright, nothing written.
        MvcResult overpay = postJson(SUPPLIER_PAYMENTS, key(), """
                {"organizationId":"%s","supplierId":"%s","amount":500.0001,
                 "paymentMethod":"CASH","occurredAt":"2026-09-21T09:00:00Z",
                 "paidDocumentType":"DIRECT_PURCHASE","paidDocumentId":"%s"}
                """.formatted(organization, noBinSupplier, purchaseId));
        assertThat(overpay.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(overpay).get("code").stringValue())
                .isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE");

        // Day 2: pay the remaining 500 exactly — fully settled.
        MvcResult secondPayment = postJson(SUPPLIER_PAYMENTS, key(), """
                {"organizationId":"%s","supplierId":"%s","amount":500.0000,
                 "paymentMethod":"CASH","occurredAt":"2026-09-21T09:00:00Z",
                 "paidDocumentType":"DIRECT_PURCHASE","paidDocumentId":"%s"}
                """.formatted(organization, noBinSupplier, purchaseId));
        assertThat(secondPayment.getResponse().getStatus()).isEqualTo(201);

        JsonNode afterSecondPayment = body(perform(get(DIRECT_PURCHASES + "/" + purchaseId)).andReturn());
        assertThat(afterSecondPayment.get("paymentStatus").stringValue()).isEqualTo("PAID");
        assertThat(afterSecondPayment.get("amountOutstanding").asDecimal()).isEqualByComparingTo("0.0000");

        assertThat(ledger.accountBalance(apControlAccount, null)).isEqualByComparingTo(apBefore);
        assertThat(ledger.accountBalance(cashAccount, null))
                .isEqualByComparingTo(cashBefore.subtract(new BigDecimal("1200.0000")));

        // Reversing the direct purchase's own entry is refused outright now (round 6, HIGH-2: a
        // generic reversal here would zero the GL inventory account while the stock it paid for
        // stays on hand) — ENTRY_OWNED_BY_DOCUMENT fires before ENTRY_HAS_ALLOCATIONS ever gets a
        // chance to, since DIRECT_PURCHASE would be refused even if nothing had been paid yet.
        UUID directPurchaseEntryId = ledger.entriesForDocument("DIRECT_PURCHASE", purchaseId)
                .get(0).id();
        MvcResult reverseAttempt = perform(post("/api/v1/journal-entries/" + directPurchaseEntryId
                        + "/reverse")
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"occurredAt":"2026-09-21T10:00:00Z"}
                                """))
                .andReturn();
        assertThat(reverseAttempt.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(reverseAttempt).get("code").stringValue())
                .isEqualTo("ACCOUNTING.ENTRY_OWNED_BY_DOCUMENT");

        assertThat(ledger.trialBalance(organization, null, null).stream()
                        .map(row -> row.net()).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("0");
    }

    // ---------------------------------------------------------------- rejections

    @Nested
    @DisplayName("rejections")
    class Rejections {

        @Test
        @DisplayName("receiving more than ordered is refused, and nothing is written")
        void overReceiptRejected() throws Exception {
            JsonNode order = createPurchaseOrder(vatSupplier, BigDecimal.TEN, new BigDecimal("100.0000"), null);
            UUID orderId = UUID.fromString(order.get("id").stringValue());
            UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
            approve(orderId);

            MvcResult result = postJson(GOODS_RECEIPTS, key(), """
                    {"purchaseOrderId":"%s","locationId":"%s","occurredAt":"2026-09-20T11:00:00Z","memo":"t",
                     "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":11,"unitCost":100.0000}]}
                    """.formatted(orderId, stockLocation, lineId, caseUom));
            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(result).get("code").stringValue()).isEqualTo("PURCHASING.OVER_RECEIPT");
            assertThat(jdbc.queryForObject(
                    "select count(*) from purchasing.goods_receipt where purchase_order_id = ?",
                    Integer.class, orderId)).isZero();
        }

        @Test
        @DisplayName("an invoice line's unit cost must match its GRN line's own cost exactly")
        void costMismatchRejected() throws Exception {
            JsonNode order = createPurchaseOrder(vatSupplier, BigDecimal.ONE, new BigDecimal("120.0000"), null);
            UUID orderId = UUID.fromString(order.get("id").stringValue());
            UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
            approve(orderId);
            JsonNode receipt = receive(orderId, lineId, BigDecimal.ONE, new BigDecimal("120.0000"));
            UUID grnLineId = UUID.fromString(receipt.get("lines").get(0).get("id").stringValue());

            MvcResult result = postJson(SUPPLIER_INVOICES, key(), """
                    {"organizationId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                     "invoiceDate":"2026-09-21","dueDate":"2026-10-21","occurredAt":"2026-09-21T09:00:00Z",
                     "lines":[{"goodsReceiptLineId":"%s","quantity":12,"unitCost":11.0000}]}
                    """.formatted(organization, vatSupplier, unique("BILL"), grnLineId));
            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(result).get("code").stringValue()).isEqualTo("PURCHASING.INVOICE_COST_MISMATCH");
        }

        @Test
        @DisplayName("billing more than a GRN line still has unbilled is refused")
        void invoiceExceedsReceiptRejected() throws Exception {
            JsonNode order = createPurchaseOrder(vatSupplier, BigDecimal.ONE, new BigDecimal("120.0000"), null);
            UUID orderId = UUID.fromString(order.get("id").stringValue());
            UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
            approve(orderId);
            JsonNode receipt = receive(orderId, lineId, BigDecimal.ONE, new BigDecimal("120.0000"));
            UUID grnLineId = UUID.fromString(receipt.get("lines").get(0).get("id").stringValue());

            MvcResult result = postJson(SUPPLIER_INVOICES, key(), """
                    {"organizationId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                     "invoiceDate":"2026-09-21","dueDate":"2026-10-21","occurredAt":"2026-09-21T09:00:00Z",
                     "lines":[{"goodsReceiptLineId":"%s","quantity":13,"unitCost":10.0000}]}
                    """.formatted(organization, vatSupplier, unique("BILL"), grnLineId));
            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(result).get("code").stringValue()).isEqualTo("PURCHASING.INVOICE_EXCEEDS_RECEIPT");
        }

        @Test
        @DisplayName("a tax code on an invoice line for a supplier with no BIN is refused, not silently zeroed")
        void vatRequiresSupplierBin() throws Exception {
            JsonNode order = createPurchaseOrder(noBinSupplier, BigDecimal.ONE, new BigDecimal("120.0000"), null);
            UUID orderId = UUID.fromString(order.get("id").stringValue());
            UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
            approve(orderId);
            JsonNode receipt = receive(orderId, lineId, BigDecimal.ONE, new BigDecimal("120.0000"));
            UUID grnLineId = UUID.fromString(receipt.get("lines").get(0).get("id").stringValue());

            MvcResult result = postJson(SUPPLIER_INVOICES, key(), """
                    {"organizationId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                     "invoiceDate":"2026-09-21","dueDate":"2026-10-21","occurredAt":"2026-09-21T09:00:00Z",
                     "lines":[{"goodsReceiptLineId":"%s","quantity":12,"unitCost":10.0000,"taxCodeId":"%s"}]}
                    """.formatted(organization, noBinSupplier, unique("BILL"), grnLineId, taxCode));
            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(result).get("code").stringValue()).isEqualTo("PURCHASING.VAT_REQUIRES_SUPPLIER_BIN");
        }

        @Test
        @DisplayName("invoicing a GRN line against a different supplier than its own receipt is 404, "
                + "not 403/409 — indistinguishable from a nonexistent line (rule 16)")
        void wrongSupplierInvoiceLineRejected() throws Exception {
            JsonNode order = createPurchaseOrder(vatSupplier, BigDecimal.ONE, new BigDecimal("120.0000"), null);
            UUID orderId = UUID.fromString(order.get("id").stringValue());
            UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
            approve(orderId);
            JsonNode receipt = receive(orderId, lineId, BigDecimal.ONE, new BigDecimal("120.0000"));
            UUID grnLineId = UUID.fromString(receipt.get("lines").get(0).get("id").stringValue());

            MvcResult result = postJson(SUPPLIER_INVOICES, key(), """
                    {"organizationId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                     "invoiceDate":"2026-09-21","dueDate":"2026-10-21","occurredAt":"2026-09-21T09:00:00Z",
                     "lines":[{"goodsReceiptLineId":"%s","quantity":12,"unitCost":10.0000}]}
                    """.formatted(organization, noBinSupplier, unique("BILL"), grnLineId));
            assertThat(result.getResponse().getStatus()).isEqualTo(404);
            assertThat(body(result).get("code").stringValue()).isEqualTo("PURCHASING.GRN_LINE_NOT_FOUND");
        }

        @Test
        @DisplayName("two lines in one invoice both billing the same GRN line cannot together exceed "
                + "its unbilled remainder — closes the same bypass PurchaseOrder.recordReceipt already "
                + "closes on the receiving side")
        void selfCollidingLinesWithinOneInvoiceRejected() throws Exception {
            JsonNode order = createPurchaseOrder(vatSupplier, BigDecimal.ONE, new BigDecimal("120.0000"), null);
            UUID orderId = UUID.fromString(order.get("id").stringValue());
            UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
            approve(orderId);
            JsonNode receipt = receive(orderId, lineId, BigDecimal.ONE, new BigDecimal("120.0000"));
            UUID grnLineId = UUID.fromString(receipt.get("lines").get(0).get("id").stringValue());

            // GRN line holds 12 base units. Two lines of 6 each, same GRN line, sum to exactly 12 —
            // must succeed. A prior bug computed "already billed" per line independently and let this
            // double the real remainder; assert first that the legitimate split-billing case still
            // works before proving the over-limit case below is refused.
            MvcResult exact = postJson(SUPPLIER_INVOICES, key(), """
                    {"organizationId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                     "invoiceDate":"2026-09-21","dueDate":"2026-10-21","occurredAt":"2026-09-21T09:00:00Z",
                     "lines":[{"goodsReceiptLineId":"%s","quantity":6,"unitCost":10.0000},
                              {"goodsReceiptLineId":"%s","quantity":6,"unitCost":10.0000}]}
                    """.formatted(organization, vatSupplier, unique("BILL"), grnLineId, grnLineId));
            assertThat(exact.getResponse().getStatus()).isEqualTo(201);
            assertThat(jdbc.queryForObject(
                    "select coalesce(sum(quantity), 0) from purchasing.supplier_invoice_line "
                            + "where goods_receipt_line_id = ?",
                    BigDecimal.class, grnLineId)).isEqualByComparingTo("12");

            // A second invoice with two lines that individually fit but together exceed what's left
            // (0 remaining) must be refused entirely — nothing partially applied.
            MvcResult exceeds = postJson(SUPPLIER_INVOICES, key(), """
                    {"organizationId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                     "invoiceDate":"2026-09-21","dueDate":"2026-10-21","occurredAt":"2026-09-21T09:00:00Z",
                     "lines":[{"goodsReceiptLineId":"%s","quantity":1,"unitCost":10.0000},
                              {"goodsReceiptLineId":"%s","quantity":1,"unitCost":10.0000}]}
                    """.formatted(organization, vatSupplier, unique("BILL2"), grnLineId, grnLineId));
            assertThat(exceeds.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(exceeds).get("code").stringValue()).isEqualTo("PURCHASING.INVOICE_EXCEEDS_RECEIPT");
            assertThat(jdbc.queryForObject(
                    "select coalesce(sum(quantity), 0) from purchasing.supplier_invoice_line "
                            + "where goods_receipt_line_id = ?",
                    BigDecimal.class, grnLineId)).isEqualByComparingTo("12");
        }

        @Test
        @DisplayName("the same supplier invoice number twice for one supplier is refused")
        void duplicateSupplierInvoiceNoRejected() throws Exception {
            JsonNode order = createPurchaseOrder(vatSupplier, new BigDecimal("2"), new BigDecimal("120.0000"), null);
            UUID orderId = UUID.fromString(order.get("id").stringValue());
            UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
            approve(orderId);
            JsonNode receipt = receive(orderId, lineId, new BigDecimal("2"), new BigDecimal("120.0000"));
            UUID grnLineId = UUID.fromString(receipt.get("lines").get(0).get("id").stringValue());
            String supplierInvoiceNo = unique("DUP");

            MvcResult first = postJson(SUPPLIER_INVOICES, key(), """
                    {"organizationId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                     "invoiceDate":"2026-09-21","dueDate":"2026-10-21","occurredAt":"2026-09-21T09:00:00Z",
                     "lines":[{"goodsReceiptLineId":"%s","quantity":12,"unitCost":10.0000}]}
                    """.formatted(organization, vatSupplier, supplierInvoiceNo, grnLineId));
            assertThat(first.getResponse().getStatus()).isEqualTo(201);

            MvcResult second = postJson(SUPPLIER_INVOICES, key(), """
                    {"organizationId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                     "invoiceDate":"2026-09-21","dueDate":"2026-10-21","occurredAt":"2026-09-21T09:00:00Z",
                     "lines":[{"goodsReceiptLineId":"%s","quantity":12,"unitCost":10.0000}]}
                    """.formatted(organization, vatSupplier, supplierInvoiceNo, grnLineId));
            assertThat(second.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(second).get("code").stringValue())
                    .isEqualTo("PURCHASING.DUPLICATE_SUPPLIER_INVOICE_NO");
        }

        @Test
        @DisplayName("the Idempotency-Key header is required on create")
        void missingIdempotencyKeyIs428() throws Exception {
            MvcResult result = postJson(PURCHASE_ORDERS, null, """
                    {"organizationId":"%s","supplierId":"%s",
                     "occurredAt":"2026-09-20T10:00:00Z",
                     "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitCost":100.0000}]}
                    """.formatted(organization, vatSupplier, product, caseUom));
            assertThat(result.getResponse().getStatus()).isEqualTo(428);
        }
    }

    @Test
    @DisplayName("replaying the same Idempotency-Key on create returns the stored order, creates nothing")
    void replayCreatesNothing() throws Exception {
        String idempotencyKey = key();
        String body = """
                {"organizationId":"%s","supplierId":"%s",
                 "occurredAt":"2026-09-20T10:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitCost":100.0000}]}
                """.formatted(organization, vatSupplier, product, caseUom);

        String firstId = body(postJson(PURCHASE_ORDERS, idempotencyKey, body)).get("id").stringValue();
        MvcResult replay = postJson(PURCHASE_ORDERS, idempotencyKey, body);

        assertThat(replay.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(replay).get("id").stringValue()).isEqualTo(firstId);
        assertThat(jdbc.queryForObject(
                "select count(*) from purchasing.purchase_order where organization_id = ? and supplier_id = ?",
                Integer.class, organization, vatSupplier)).isEqualTo(1);
    }

    @Test
    @DisplayName("replaying the same key on approve returns the stored result, does not re-run the transition")
    void approveReplayCreatesNothing() throws Exception {
        JsonNode order = createPurchaseOrder(vatSupplier, BigDecimal.ONE, new BigDecimal("100.0000"), null);
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        String idempotencyKey = key();

        MvcResult first = perform(post(PURCHASE_ORDERS + "/" + orderId + "/approve")
                        .header("Idempotency-Key", idempotencyKey)).andReturn();
        MvcResult replay = perform(post(PURCHASE_ORDERS + "/" + orderId + "/approve")
                        .header("Idempotency-Key", idempotencyKey)).andReturn();

        assertThat(first.getResponse().getStatus()).isEqualTo(200);
        assertThat(replay.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(replay).get("version").longValue()).isEqualTo(body(first).get("version").longValue());
        assertThat(jdbc.queryForObject("select version from purchasing.purchase_order where id = ?",
                Long.class, orderId)).isEqualTo(1L);
    }

    @Test
    @DisplayName("replaying the same key on cancel does not re-run the transition")
    void cancelReplayCreatesNothing() throws Exception {
        JsonNode order = createPurchaseOrder(vatSupplier, BigDecimal.ONE, new BigDecimal("100.0000"), null);
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        String idempotencyKey = key();

        perform(post(PURCHASE_ORDERS + "/" + orderId + "/cancel").header("Idempotency-Key", idempotencyKey));
        MvcResult replay = perform(post(PURCHASE_ORDERS + "/" + orderId + "/cancel")
                        .header("Idempotency-Key", idempotencyKey)).andReturn();

        assertThat(replay.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(replay).get("status").stringValue()).isEqualTo("CANCELLED");
    }

    @Test
    @DisplayName("replaying the same key on close does not re-run the transition")
    void closeReplayCreatesNothing() throws Exception {
        JsonNode order = createPurchaseOrder(vatSupplier, BigDecimal.ONE, new BigDecimal("100.0000"), null);
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
        approve(orderId);
        receive(orderId, lineId, new BigDecimal("0.5"), new BigDecimal("100.0000"));
        String idempotencyKey = key();

        perform(post(PURCHASE_ORDERS + "/" + orderId + "/close").header("Idempotency-Key", idempotencyKey));
        MvcResult replay = perform(post(PURCHASE_ORDERS + "/" + orderId + "/close")
                        .header("Idempotency-Key", idempotencyKey)).andReturn();

        assertThat(replay.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(replay).get("status").stringValue()).isEqualTo("CLOSED");
    }

    @Test
    @DisplayName("replaying the same key on receive returns the stored receipt, creates no second row")
    void receiveReplayCreatesNothing() throws Exception {
        JsonNode order = createPurchaseOrder(vatSupplier, BigDecimal.ONE, new BigDecimal("100.0000"), null);
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
        approve(orderId);
        String idempotencyKey = key();
        String receiveBody = """
                {"purchaseOrderId":"%s","locationId":"%s","occurredAt":"2026-09-20T11:00:00Z",
                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":1,"unitCost":100.0000}]}
                """.formatted(orderId, stockLocation, lineId, caseUom);

        String firstId = body(postJson(GOODS_RECEIPTS, idempotencyKey, receiveBody)).get("id").stringValue();
        MvcResult replay = postJson(GOODS_RECEIPTS, idempotencyKey, receiveBody);

        assertThat(replay.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(replay).get("id").stringValue()).isEqualTo(firstId);
        assertThat(jdbc.queryForObject(
                "select count(*) from purchasing.goods_receipt where purchase_order_id = ?",
                Integer.class, orderId)).isEqualTo(1);
    }

    @Test
    @DisplayName("replaying the same key on reverse returns the stored mirror, creates no second row")
    void reverseReplayCreatesNothing() throws Exception {
        JsonNode order = createPurchaseOrder(vatSupplier, BigDecimal.ONE, new BigDecimal("100.0000"), null);
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
        approve(orderId);
        JsonNode receipt = receive(orderId, lineId, BigDecimal.ONE, new BigDecimal("100.0000"));
        UUID receiptId = UUID.fromString(receipt.get("id").stringValue());
        String idempotencyKey = key();

        MvcResult first = reverseRequest(receiptId, idempotencyKey);
        MvcResult replay = reverseRequest(receiptId, idempotencyKey);

        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        assertThat(replay.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(replay).get("id").stringValue()).isEqualTo(body(first).get("id").stringValue());
        assertThat(jdbc.queryForObject(
                "select count(*) from purchasing.goods_receipt where reversal_of_id = ?",
                Integer.class, receiptId)).isEqualTo(1);
    }

    @Test
    @DisplayName("replaying the same key on a supplier invoice returns the stored invoice, creates no second row")
    void invoiceReplayCreatesNothing() throws Exception {
        JsonNode order = createPurchaseOrder(vatSupplier, BigDecimal.ONE, new BigDecimal("120.0000"), null);
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
        approve(orderId);
        JsonNode receipt = receive(orderId, lineId, BigDecimal.ONE, new BigDecimal("120.0000"));
        UUID grnLineId = UUID.fromString(receipt.get("lines").get(0).get("id").stringValue());
        String idempotencyKey = key();
        String invoiceBody = """
                {"organizationId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                 "invoiceDate":"2026-09-21","dueDate":"2026-10-21","occurredAt":"2026-09-21T09:00:00Z",
                 "lines":[{"goodsReceiptLineId":"%s","quantity":12,"unitCost":10.0000}]}
                """.formatted(organization, vatSupplier, unique("BILL"), grnLineId);

        String firstId = body(postJson(SUPPLIER_INVOICES, idempotencyKey, invoiceBody)).get("id").stringValue();
        MvcResult replay = postJson(SUPPLIER_INVOICES, idempotencyKey, invoiceBody);

        assertThat(replay.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(replay).get("id").stringValue()).isEqualTo(firstId);
        assertThat(jdbc.queryForObject(
                "select count(*) from purchasing.supplier_invoice where id = ?",
                Integer.class, UUID.fromString(firstId))).isEqualTo(1);
    }

    @Test
    @DisplayName("replaying the same key on a supplier payment creates no second row, and no second "
            + "allocation row")
    void paymentReplayCreatesNothing() throws Exception {
        String purchaseBody = """
                {"organizationId":"%s","locationId":"%s","supplierId":"%s",
                 "occurredAt":"2026-09-20T10:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitCost":100.0000}]}
                """.formatted(organization, stockLocation, noBinSupplier, product, baseUom);
        UUID purchaseId = UUID.fromString(body(postJson(DIRECT_PURCHASES, key(), purchaseBody))
                .get("id").stringValue());

        String idempotencyKey = key();
        String paymentBody = """
                {"organizationId":"%s","supplierId":"%s","amount":100.0000,
                 "paymentMethod":"BANK_TRANSFER","occurredAt":"2026-09-25T09:00:00Z",
                 "paidDocumentType":"DIRECT_PURCHASE","paidDocumentId":"%s"}
                """.formatted(organization, noBinSupplier, purchaseId);

        String firstId = body(postJson(SUPPLIER_PAYMENTS, idempotencyKey, paymentBody)).get("id").stringValue();
        MvcResult replay = postJson(SUPPLIER_PAYMENTS, idempotencyKey, paymentBody);

        assertThat(replay.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(replay).get("id").stringValue()).isEqualTo(firstId);
        assertThat(jdbc.queryForObject("select count(*) from purchasing.supplier_payment where supplier_id = ?",
                Integer.class, noBinSupplier)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select count(*) from accounting.live_allocation where debit_line_id in "
                        + "(select l.id from accounting.journal_line l join accounting.journal_entry je on je.id = l.journal_entry_id "
                        + "where je.source_doc_id = ?)",
                Integer.class, UUID.fromString(firstId))).isEqualTo(1);
    }

    @Test
    @DisplayName("replaying the same key on a direct purchase creates no second row")
    void directPurchaseReplayCreatesNothing() throws Exception {
        String idempotencyKey = key();
        String purchaseBody = """
                {"organizationId":"%s","locationId":"%s","supplierId":"%s",
                 "occurredAt":"2026-09-20T10:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitCost":50.0000}]}
                """.formatted(organization, stockLocation, noBinSupplier, product, baseUom);

        String firstId = body(postJson(DIRECT_PURCHASES, idempotencyKey, purchaseBody)).get("id").stringValue();
        MvcResult replay = postJson(DIRECT_PURCHASES, idempotencyKey, purchaseBody);

        assertThat(replay.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(replay).get("id").stringValue()).isEqualTo(firstId);
        assertThat(jdbc.queryForObject("select count(*) from purchasing.direct_purchase where supplier_id = ?",
                Integer.class, noBinSupplier)).isEqualTo(1);
    }

    @Test
    @DisplayName("reversing a GRN gives PO capacity back, reverses stock, posts the mirror journal entry; "
            + "a second reverse is refused")
    void goodsReceiptReversal() throws Exception {
        JsonNode order = createPurchaseOrder(vatSupplier, BigDecimal.TEN, new BigDecimal("120.0000"), null);
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
        approve(orderId);
        JsonNode receipt = receive(orderId, lineId, BigDecimal.TEN, new BigDecimal("120.0000"));
        UUID receiptId = UUID.fromString(receipt.get("id").stringValue());
        UUID batchId = UUID.fromString(receipt.get("lines").get(0).get("batchId").stringValue());

        assertThat(ledger.accountBalance(grniAccount, null)).isEqualByComparingTo("-1200.0000");
        assertThat(jdbc.queryForObject(
                "select quantity_on_hand from inventory.stock_balance where location_id = ? and product_id = ? and batch_id = ?",
                BigDecimal.class, stockLocation, product, batchId)).isEqualByComparingTo("120");

        MvcResult reversed = reverseRequest(receiptId, key());
        assertThat(reversed.getResponse().getStatus()).isEqualTo(201);
        JsonNode mirror = body(reversed);
        assertThat(mirror.get("reversalOfId").stringValue()).isEqualTo(receiptId.toString());
        assertThat(mirror.get("lines").get(0).get("quantity").asDecimal()).isEqualByComparingTo("-120");

        assertThat(jdbc.queryForObject(
                "select quantity_on_hand from inventory.stock_balance where location_id = ? and product_id = ? and batch_id = ?",
                BigDecimal.class, stockLocation, product, batchId)).isEqualByComparingTo("0");
        assertThat(ledger.accountBalance(grniAccount, null)).isEqualByComparingTo("0.0000");

        JsonNode orderAfterReversal = body(perform(get(PURCHASE_ORDERS + "/" + orderId)).andReturn());
        assertThat(orderAfterReversal.get("lines").get(0).get("receivedQuantity").asDecimal())
                .isEqualByComparingTo("0");
        assertThat(orderAfterReversal.get("status").stringValue()).isEqualTo("APPROVED");

        MvcResult secondReverse = reverseRequest(receiptId, key());
        assertThat(secondReverse.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(secondReverse).get("code").stringValue())
                .isEqualTo("PURCHASING.GOODS_RECEIPT_ALREADY_REVERSED");
    }

    @Test
    @DisplayName("a goods receipt with a line already billed on a supplier invoice cannot be reversed — "
            + "would otherwise leave GRNI and AP dangling for goods that no longer exist")
    void cannotReverseAnInvoicedGoodsReceipt() throws Exception {
        JsonNode order = createPurchaseOrder(vatSupplier, BigDecimal.ONE, new BigDecimal("120.0000"), null);
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
        approve(orderId);
        JsonNode receipt = receive(orderId, lineId, BigDecimal.ONE, new BigDecimal("120.0000"));
        UUID receiptId = UUID.fromString(receipt.get("id").stringValue());
        UUID grnLineId = UUID.fromString(receipt.get("lines").get(0).get("id").stringValue());

        MvcResult invoiceResult = postJson(SUPPLIER_INVOICES, key(), """
                {"organizationId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                 "invoiceDate":"2026-09-21","dueDate":"2026-10-21","occurredAt":"2026-09-21T09:00:00Z",
                 "lines":[{"goodsReceiptLineId":"%s","quantity":12,"unitCost":10.0000}]}
                """.formatted(organization, vatSupplier, unique("BILL"), grnLineId));
        assertThat(invoiceResult.getResponse().getStatus()).isEqualTo(201);
        assertThat(ledger.accountBalance(grniAccount, null)).isEqualByComparingTo("0.0000");

        MvcResult reverseResult = reverseRequest(receiptId, key());
        assertThat(reverseResult.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(reverseResult).get("code").stringValue())
                .isEqualTo("PURCHASING.GOODS_RECEIPT_ALREADY_INVOICED");

        // Nothing moved: GRNI stays cleared, AP stays owed, the PO's received quantity is untouched.
        assertThat(ledger.accountBalance(grniAccount, null)).isEqualByComparingTo("0.0000");
        assertThat(ledger.accountBalance(apControlAccount, null)).isEqualByComparingTo("-120.0000");
        assertThat(jdbc.queryForObject(
                "select received_quantity from purchasing.purchase_order_line where id = ?",
                BigDecimal.class, lineId)).isEqualByComparingTo("12");
    }

    @Test
    @DisplayName("test 8 for this module — receiving into a closed fiscal period rolls back the whole "
            + "transaction: no GRN row, no stock movement, no PO quantity change")
    void closedFiscalPeriodRejectsReceive() throws Exception {
        JsonNode order = createPurchaseOrder(vatSupplier, BigDecimal.ONE, new BigDecimal("120.0000"), null);
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
        approve(orderId);

        jdbc.update("update accounting.fiscal_period set status = 'CLOSED' where id = ?", fiscalPeriod);

        MvcResult result = postJson(GOODS_RECEIPTS, key(), """
                {"purchaseOrderId":"%s","locationId":"%s","occurredAt":"2026-09-20T11:00:00Z",
                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":1,"unitCost":120.0000}]}
                """.formatted(orderId, stockLocation, lineId, caseUom));
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(result).get("code").stringValue()).isEqualTo("ACCOUNTING.PERIOD_CLOSED");

        assertThat(jdbc.queryForObject(
                "select count(*) from purchasing.goods_receipt where purchase_order_id = ?",
                Integer.class, orderId)).isZero();
        assertThat(jdbc.queryForObject(
                "select received_quantity from purchasing.purchase_order_line where id = ?",
                BigDecimal.class, lineId)).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject(
                "select count(*) from inventory.stock_movement where source_doc_type = 'GRN' and source_doc_id in "
                        + "(select id from purchasing.goods_receipt where purchase_order_id = ?)",
                Integer.class, orderId)).isZero();
    }

    @Test
    @DisplayName("GET /purchase-orders does not issue one extra statement per order — "
            + "PurchaseOrderRepository fetch-joins lines instead of lazy-loading them per row")
    void listDoesNotIssueOneQueryPerOrder() throws Exception {
        createPurchaseOrder(vatSupplier, BigDecimal.ONE, new BigDecimal("100.0000"), null);
        Statistics stats = statistics();
        stats.clear();
        MvcResult resultForOne = perform(get(PURCHASE_ORDERS).param("organizationId", organization.toString()))
                .andReturn();
        long statementsForOne = stats.getPrepareStatementCount();
        assertThat(resultForOne.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(resultForOne).get("items")).hasSize(1);

        for (int i = 0; i < 9; i++) {
            createPurchaseOrder(vatSupplier, BigDecimal.ONE, new BigDecimal("100.0000"), null);
        }
        stats.clear();
        MvcResult resultForTen = perform(get(PURCHASE_ORDERS).param("organizationId", organization.toString()))
                .andReturn();
        long statementsForTen = stats.getPrepareStatementCount();
        assertThat(resultForTen.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(resultForTen).get("items")).hasSize(10);
        assertThat(body(resultForTen).get("nextCursor").isNull()).isTrue();

        // The proof that matters: statement count is a fixed cost (the id page, then one fetch-joined
        // rows query) that does not scale with row count. An N+1 measured 5 statements for 1 order
        // and 14 for 10 before this fix — the exact defect this asserts is gone, not an arbitrary
        // threshold that would coincidentally pass either way.
        assertThat(statementsForTen).isEqualTo(statementsForOne);
    }

    @Test
    @DisplayName("the list endpoint keyset-paginates: a page-sized limit returns a cursor, and paging "
            + "through it visits every order exactly once, newest first")
    void listPaginatesWithACursor() throws Exception {
        List<UUID> createdIds = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            JsonNode order = createPurchaseOrder(vatSupplier, BigDecimal.ONE, new BigDecimal("100.0000"), null);
            createdIds.add(UUID.fromString(order.get("id").stringValue()));
        }

        List<UUID> seen = new ArrayList<>();
        String cursor = null;
        for (int page = 0; page < 10 && (page == 0 || cursor != null); page++) {
            MockHttpServletRequestBuilder request = get(PURCHASE_ORDERS)
                    .param("organizationId", organization.toString())
                    .param("limit", "2");
            if (cursor != null) {
                request = request.param("cursor", cursor);
            }
            JsonNode pageBody = body(perform(request).andReturn());
            pageBody.get("items").forEach(entry -> seen.add(UUID.fromString(entry.get("id").stringValue())));

            JsonNode next = pageBody.get("nextCursor");
            cursor = next == null || next.isNull() ? null : next.stringValue();
        }

        // Newest first, and every created order visited exactly once — no gap, no duplicate.
        List<UUID> expectedNewestFirst = new ArrayList<>(createdIds);
        Collections.reverse(expectedNewestFirst);
        assertThat(seen).containsExactlyElementsOf(expectedNewestFirst);
    }

    @Test
    @DisplayName("each document type increments its own purchasing.document.posted counter exactly "
            + "once per genuine command, never on a replay")
    void writesIncrementDocumentPostedMetric() throws Exception {
        double before = meterRegistry.counter("purchasing.document.posted", "type", "purchase_order")
                .count();

        String idempotencyKey = key();
        String body = """
                {"organizationId":"%s","supplierId":"%s",
                 "occurredAt":"2026-09-20T10:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitCost":100.0000}]}
                """.formatted(organization, vatSupplier, product, caseUom);

        postJson(PURCHASE_ORDERS, idempotencyKey, body);
        assertThat(meterRegistry.counter("purchasing.document.posted", "type", "purchase_order").count())
                .isEqualTo(before + 1);

        // A replay of the same key never re-runs doCreate, so the counter must not move again.
        postJson(PURCHASE_ORDERS, idempotencyKey, body);
        assertThat(meterRegistry.counter("purchasing.document.posted", "type", "purchase_order").count())
                .isEqualTo(before + 1);
    }

    @Test
    @DisplayName("plan 13's supplier statement lists every purchase and every payment, chronological, "
            + "with which purchase each payment settled")
    void supplierStatementShowsEveryPurchaseAndPayment() throws Exception {
        UUID purchase1 = UUID.fromString(body(postJson(DIRECT_PURCHASES, key(), """
                {"organizationId":"%s","locationId":"%s","supplierId":"%s",
                 "occurredAt":"2026-09-20T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":20,"unitCost":50.0000}]}
                """.formatted(organization, stockLocation, noBinSupplier, product, baseUom)))
                .get("id").stringValue());

        postJson(SUPPLIER_PAYMENTS, key(), """
                {"organizationId":"%s","supplierId":"%s","amount":700.0000,
                 "paymentMethod":"CASH","occurredAt":"2026-09-20T18:00:00Z",
                 "paidDocumentType":"DIRECT_PURCHASE","paidDocumentId":"%s"}
                """.formatted(organization, noBinSupplier, purchase1));

        UUID purchase2 = UUID.fromString(body(postJson(DIRECT_PURCHASES, key(), """
                {"organizationId":"%s","locationId":"%s","supplierId":"%s",
                 "occurredAt":"2026-09-21T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":6,"unitCost":50.0000}]}
                """.formatted(organization, stockLocation, noBinSupplier, product, baseUom)))
                .get("id").stringValue());
        postJson(SUPPLIER_PAYMENTS, key(), """
                {"organizationId":"%s","supplierId":"%s","amount":300.0000,
                 "paymentMethod":"CASH","occurredAt":"2026-09-21T09:30:00Z",
                 "paidDocumentType":"DIRECT_PURCHASE","paidDocumentId":"%s"}
                """.formatted(organization, noBinSupplier, purchase2));

        JsonNode statement = body(perform(get("/api/v1/suppliers/" + noBinSupplier + "/statement")
                        .param("organizationId", organization.toString()))
                .andReturn());

        assertThat(statement).hasSize(4);
        assertThat(statement.get(0).get("documentType").stringValue()).isEqualTo("DIRECT_PURCHASE");
        assertThat(statement.get(0).get("documentId").stringValue()).isEqualTo(purchase1.toString());
        assertThat(statement.get(0).get("amount").asDecimal()).isEqualByComparingTo("1000.0000");
        assertThat(statement.get(0).get("amountOutstanding").asDecimal()).isEqualByComparingTo("300.0000");
        assertThat(statement.get(1).get("documentType").stringValue()).isEqualTo("PAYMENT");
        assertThat(statement.get(1).get("amount").asDecimal()).isEqualByComparingTo("700.0000");
        assertThat(statement.get(1).get("settledDocumentType").stringValue()).isEqualTo("DIRECT_PURCHASE");
        assertThat(statement.get(1).get("settledDocumentId").stringValue()).isEqualTo(purchase1.toString());
        assertThat(statement.get(2).get("documentType").stringValue()).isEqualTo("DIRECT_PURCHASE");
        assertThat(statement.get(2).get("documentId").stringValue()).isEqualTo(purchase2.toString());
        assertThat(statement.get(2).get("amount").asDecimal()).isEqualByComparingTo("300.0000");
        assertThat(statement.get(2).get("amountOutstanding").asDecimal()).isEqualByComparingTo("0.0000");
        assertThat(statement.get(3).get("documentType").stringValue()).isEqualTo("PAYMENT");
        assertThat(statement.get(3).get("settledDocumentId").stringValue()).isEqualTo(purchase2.toString());
    }

    @Test
    @DisplayName("PAID_DOCUMENT_NOT_FOUND is identical whether the id is fake, belongs to another "
            + "supplier, or names a document of the wrong type — rule 16")
    void paidDocumentNotFoundIsIndistinguishableAcrossCauses() throws Exception {
        UUID realPurchase = UUID.fromString(body(postJson(DIRECT_PURCHASES, key(), """
                {"organizationId":"%s","locationId":"%s","supplierId":"%s",
                 "occurredAt":"2026-09-20T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitCost":50.0000}]}
                """.formatted(organization, stockLocation, noBinSupplier, product, baseUom)))
                .get("id").stringValue());

        String payFake = """
                {"organizationId":"%s","supplierId":"%s","amount":50.0000,
                 "paymentMethod":"CASH","occurredAt":"2026-09-20T10:00:00Z",
                 "paidDocumentType":"DIRECT_PURCHASE","paidDocumentId":"%s"}
                """.formatted(organization, noBinSupplier, UUID.randomUUID());
        String payWrongSupplier = """
                {"organizationId":"%s","supplierId":"%s","amount":50.0000,
                 "paymentMethod":"CASH","occurredAt":"2026-09-20T10:00:00Z",
                 "paidDocumentType":"DIRECT_PURCHASE","paidDocumentId":"%s"}
                """.formatted(organization, vatSupplier, realPurchase);
        String payWrongType = """
                {"organizationId":"%s","supplierId":"%s","amount":50.0000,
                 "paymentMethod":"CASH","occurredAt":"2026-09-20T10:00:00Z",
                 "paidDocumentType":"SUPPLIER_INVOICE","paidDocumentId":"%s"}
                """.formatted(organization, noBinSupplier, realPurchase);

        MvcResult fake = postJson(SUPPLIER_PAYMENTS, key(), payFake);
        MvcResult wrongSupplier = postJson(SUPPLIER_PAYMENTS, key(), payWrongSupplier);
        MvcResult wrongType = postJson(SUPPLIER_PAYMENTS, key(), payWrongType);

        for (MvcResult result : List.of(fake, wrongSupplier, wrongType)) {
            assertThat(result.getResponse().getStatus()).isEqualTo(404);
            assertThat(body(result).get("code").stringValue()).isEqualTo("PURCHASING.PAID_DOCUMENT_NOT_FOUND");
        }
        assertThat(jdbc.queryForObject(
                "select count(*) from purchasing.supplier_payment where supplier_id in (?, ?)",
                Integer.class, noBinSupplier, vatSupplier)).isZero();
    }

    @Test
    @DisplayName("a DirectPurchase whose entry has already been reversed cannot still be paid — "
            + "module-auditor CRITICAL, originally proven through the generic reversal endpoint; "
            + "round 6 closed that endpoint for DIRECT_PURCHASE entirely (it split the stock ledger "
            + "from the general ledger — HIGH-2), so the reversed state is now seeded directly to "
            + "keep testing the underlying AllocationServiceImpl guard, which does not care how an "
            + "entry came to be reversed")
    void cannotPayADirectPurchaseThatHasBeenReversed() throws Exception {
        MvcResult created = postJson(DIRECT_PURCHASES, key(), """
                {"organizationId":"%s","locationId":"%s","supplierId":"%s",
                 "occurredAt":"2026-09-20T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":20,"unitCost":50.0000}]}
                """.formatted(organization, stockLocation, noBinSupplier, product, baseUom));
        UUID purchaseId = UUID.fromString(body(created).get("id").stringValue());
        UUID entryId = ledger.entriesForDocument("DIRECT_PURCHASE", purchaseId).get(0).id();

        // Reversal is no longer reachable through the API for this source type (round 6, HIGH-2) —
        // seed the reversal row directly. One atomic statement: accounting.assert_entry_has_lines()
        // fires at statement end, so a separate later insert of the lines finds zero and refuses it.
        jdbc.update("""
                WITH e AS (
                    INSERT INTO accounting.journal_entry
                        (entry_no, organization_id, fiscal_period_id, occurred_at,
                         source_doc_type, source_doc_id, reversal_of_id)
                    VALUES (?, ?, ?, now(), 'REVERSAL', ?, ?) RETURNING id
                )
                INSERT INTO accounting.journal_line (journal_entry_id, line_no, account_id, debit, credit)
                SELECT e.id, x.line_no, x.account_id, x.debit, x.credit FROM e,
                    (VALUES (1, ?::uuid, 0::numeric, 1000::numeric),
                            (2, ?::uuid, 1000::numeric, 0::numeric)) AS x(line_no, account_id, debit, credit)
                """, unique("REV"), organization, fiscalPeriod, purchaseId, entryId,
                inventoryAccount, apControlAccount);
        assertThat(ledger.accountBalance(apControlAccount, null)).isEqualByComparingTo("0.0000");

        MvcResult payment = postJson(SUPPLIER_PAYMENTS, key(), """
                {"organizationId":"%s","supplierId":"%s","amount":1000.0000,
                 "paymentMethod":"CASH","occurredAt":"2026-09-20T12:00:00Z",
                 "paidDocumentType":"DIRECT_PURCHASE","paidDocumentId":"%s"}
                """.formatted(organization, noBinSupplier, purchaseId));

        assertThat(payment.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(payment).get("code").stringValue()).isEqualTo("ACCOUNTING.ALREADY_REVERSED");
        // The AP account must stay net zero — no cash left the bank against a voided payable.
        assertThat(ledger.accountBalance(apControlAccount, null)).isEqualByComparingTo("0.0000");
        assertThat(jdbc.queryForObject("select count(*) from purchasing.supplier_payment where supplier_id = ?",
                Integer.class, noBinSupplier)).isZero();
    }

    @Test
    @DisplayName("a DirectPurchase total carrying more than 4 decimal places still reaches PAID — "
            + "module-auditor MEDIUM: quantity(19,6) * unitCost(19,4) can produce up to 10 decimals, "
            + "which no payment could ever exactly exhaust before total() rounded once at the source")
    void directPurchaseWithManyDecimalPlacesStillReachesPaid() throws Exception {
        MvcResult created = postJson(DIRECT_PURCHASES, key(), """
                {"organizationId":"%s","locationId":"%s","supplierId":"%s",
                 "occurredAt":"2026-09-20T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1.000001,"unitCost":1.0000}]}
                """.formatted(organization, stockLocation, noBinSupplier, product, baseUom));
        JsonNode purchase = body(created);
        UUID purchaseId = UUID.fromString(purchase.get("id").stringValue());
        // Rounded once at the source: 1.000001 -> 1.0000, not left as a 10-decimal figure.
        assertThat(purchase.get("amountOutstanding").asDecimal()).isEqualByComparingTo("1.0000");

        MvcResult payment = postJson(SUPPLIER_PAYMENTS, key(), """
                {"organizationId":"%s","supplierId":"%s","amount":1.0000,
                 "paymentMethod":"CASH","occurredAt":"2026-09-20T10:00:00Z",
                 "paidDocumentType":"DIRECT_PURCHASE","paidDocumentId":"%s"}
                """.formatted(organization, noBinSupplier, purchaseId));
        assertThat(payment.getResponse().getStatus()).isEqualTo(201);

        JsonNode afterPayment = body(perform(get(DIRECT_PURCHASES + "/" + purchaseId)).andReturn());
        assertThat(afterPayment.get("paymentStatus").stringValue()).isEqualTo("PAID");
        assertThat(afterPayment.get("amountOutstanding").asDecimal()).isEqualByComparingTo("0.0000");
    }

    // ---------------------------------------------------------------- payment terms (core plan 43, X3e)

    private UUID paymentTerm(String code, String lines) throws Exception {
        MvcResult made = postJson("/api/v1/payment-terms", key(), """
                {"organizationId":"%s","code":"%s","name":"Term %s","lines":%s}
                """.formatted(organization, unique(code), code, lines));
        assertThat(made.getResponse().getStatus()).as(made.getResponse().getContentAsString()).isEqualTo(201);
        return UUID.fromString(body(made).get("id").stringValue());
    }

    /** A purchase order for 10 cases received in full: returns the goods receipt line to bill (1200 a case = 12000, +15% VAT = 13800). */
    private UUID receivedLineToBill() throws Exception {
        JsonNode order = createPurchaseOrder(vatSupplier, new BigDecimal("10"), new BigDecimal("1200.0000"), null);
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        approve(orderId);
        JsonNode receipt = receive(orderId, UUID.fromString(order.get("lines").get(0).get("id").stringValue()),
                new BigDecimal("10"), new BigDecimal("1200.0000"));
        return UUID.fromString(receipt.get("lines").get(0).get("id").stringValue());
    }

    private MvcResult billIt(UUID goodsReceiptLineId, String dueAndTerm) throws Exception {
        return postJson(SUPPLIER_INVOICES, key(), """
                {"organizationId":"%s","supplierId":"%s","supplierInvoiceNo":"%s","invoiceDate":"2026-09-21",
                 "occurredAt":"2026-09-21T09:00:00Z"%s,
                 "lines":[{"goodsReceiptLineId":"%s","quantity":120,"unitCost":100.0000,"taxCodeId":"%s"}]}
                """.formatted(organization, vatSupplier, unique("BILL"), dueAndTerm.isEmpty() ? "" : "," + dueAndTerm,
                goodsReceiptLineId, taxCode));
    }

    @Test
    @DisplayName("a supplier invoice paid by a term falls due in instalments: one payable line each with its date, the invoice's due date is the last, a payment settles the earliest first")
    void supplierInvoiceByATermFallsDueInInstalments() throws Exception {
        UUID term = paymentTerm("T4060", "[{\"percent\":40,\"days\":30},{\"percent\":60,\"days\":60}]");

        MvcResult made = billIt(receivedLineToBill(), "\"paymentTermId\":\"" + term + "\"");

        assertThat(made.getResponse().getStatus()).as(made.getResponse().getContentAsString()).isEqualTo(201);
        JsonNode invoice = body(made);
        assertThat(invoice.get("dueDate").stringValue()).as("the last instalment").isEqualTo("2026-11-20");
        assertThat(invoice.get("instalments")).hasSize(2);
        assertThat(invoice.get("instalments").get(0).get("dueOn").stringValue()).isEqualTo("2026-10-21");
        assertThat(invoice.get("instalments").get(0).get("amount").asDecimal()).isEqualByComparingTo("5520.0000");
        assertThat(invoice.get("instalments").get(1).get("dueOn").stringValue()).isEqualTo("2026-11-20");
        assertThat(invoice.get("instalments").get(1).get("amount").asDecimal()).isEqualByComparingTo("8280.0000");
        UUID invoiceId = UUID.fromString(invoice.get("id").stringValue());
        assertThat(jdbc.queryForList("""
                SELECT l.due_on::text || ' ' || l.credit FROM accounting.journal_line l
                JOIN accounting.journal_entry e ON e.id = l.journal_entry_id
                WHERE e.source_doc_type = 'SUPPLIER_INVOICE' AND e.source_doc_id = ? AND l.account_id = ? ORDER BY l.line_no""",
                String.class, invoiceId, apControlAccount)).as("two payable lines, in due order")
                .containsExactly("2026-10-21 5520.0000", "2026-11-20 8280.0000");
        assertThat(ledger.accountBalance(apControlAccount, null)).isEqualByComparingTo("-13800.0000");

        MvcResult paid = postJson(SUPPLIER_PAYMENTS, key(), """
                {"organizationId":"%s","supplierId":"%s","amount":6000.0000,"paymentMethod":"BANK_TRANSFER",
                 "occurredAt":"2026-09-25T09:00:00Z","paidDocumentType":"SUPPLIER_INVOICE","paidDocumentId":"%s"}
                """.formatted(organization, vatSupplier, invoiceId));
        assertThat(paid.getResponse().getStatus()).isEqualTo(201);

        JsonNode items = body(perform(get("/api/v1/suppliers/" + vatSupplier + "/open-items")
                .param("organizationId", organization.toString())).andReturn());
        assertThat(items.get("items")).as("the first instalment is settled, 480 of the second too").hasSize(1);
        assertThat(items.get("items").get(0).get("dueOn").stringValue()).isEqualTo("2026-11-20");
        assertThat(items.get("items").get(0).get("open").asDecimal()).isEqualByComparingTo("7800.0000");
    }

    @Test
    @DisplayName("an invoice that names no term records its due date on its one payable line, and the response says so")
    void supplierInvoiceWithoutATermStampsItsDueDate() throws Exception {
        JsonNode invoice = body(billIt(receivedLineToBill(), ""));

        assertThat(invoice.get("dueDate").stringValue()).isEqualTo("2026-10-21");
        assertThat(invoice.get("instalments")).hasSize(1);
        assertThat(invoice.get("instalments").get(0).get("dueOn").stringValue()).isEqualTo("2026-10-21");
        assertThat(invoice.get("instalments").get(0).get("amount").asDecimal()).isEqualByComparingTo("13800.0000");

        JsonNode explicit = body(billIt(receivedLineToBill(), "\"dueDate\":\"2026-12-01\""));
        assertThat(explicit.get("instalments").get(0).get("dueOn").stringValue()).isEqualTo("2026-12-01");
    }

    @Test
    @DisplayName("a due date and a term together are refused, an archived term and another organization's are refused, and a refused invoice writes nothing")
    void supplierInvoiceTermRefusals() throws Exception {
        UUID term = paymentTerm("TARCH", "[{\"percent\":100,\"days\":10}]");
        UUID line = receivedLineToBill();
        int invoices = jdbc.queryForObject("SELECT count(*) FROM purchasing.supplier_invoice WHERE organization_id = ?", Integer.class, organization);

        MvcResult both = billIt(line, "\"dueDate\":\"2026-10-30\",\"paymentTermId\":\"" + term + "\"");
        assertThat(both.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(both).get("code").stringValue()).isEqualTo("PURCHASING.DUE_DATE_AND_TERM_AMBIGUOUS");

        perform(post("/api/v1/payment-terms/" + term + "/archive")).andReturn();
        MvcResult archived = billIt(line, "\"paymentTermId\":\"" + term + "\"");
        assertThat(archived.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(archived).get("code").stringValue()).isEqualTo("ACCOUNTING.PAYMENT_TERM_ARCHIVED");

        UUID otherOrg = TestIdentities.organization(jdbc, "PTO");
        UUID theirTerm = jdbc.queryForObject("INSERT INTO accounting.payment_term (organization_id, code, name) VALUES (?, 'THEIRS', 'Theirs') RETURNING id",
                UUID.class, otherOrg);
        jdbc.update("INSERT INTO accounting.payment_term_line (payment_term_id, line_no, percent, days) VALUES (?, 0, 100, 5)", theirTerm);
        for (UUID missing : List.of(theirTerm, UUID.randomUUID())) {
            MvcResult refused = billIt(line, "\"paymentTermId\":\"" + missing + "\"");
            assertThat(refused.getResponse().getStatus()).isEqualTo(404);
            assertThat(body(refused).get("code").stringValue()).as("another organization's term looks like none (rule 16)")
                    .isEqualTo("ACCOUNTING.PAYMENT_TERM_NOT_FOUND");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM purchasing.supplier_invoice WHERE organization_id = ?", Integer.class, organization))
                .isEqualTo(invoices);
    }
}
