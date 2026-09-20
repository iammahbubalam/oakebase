package com.oakebase.purchasing;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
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

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * HTTP vertical slice for the whole purchasing module — the full document chain
 * (PurchaseOrder → GoodsReceipt → SupplierInvoice → SupplierPayment) plus DirectPurchase, exercised
 * through {@code /api/v1} exactly as a real caller would. Fixtures (organization, branch,
 * warehouse, product, UoM conversion, suppliers, chart of accounts, tax code, fiscal year) are raw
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

    private String bearer;
    private UUID organization;
    private UUID branch;
    private UUID warehouse;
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
        return prefix + (System.nanoTime() % 1000000);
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

        branch = jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, 'HQ')
                RETURNING id
                """, UUID.class, organization, unique("BR"));

        warehouse = jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name) VALUES (?, ?, 'Main')
                RETURNING id
                """, UUID.class, organization, unique("WH"));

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

    // ---------------------------------------------------------------- fixtures: PO → approved

    private JsonNode createPurchaseOrder(UUID supplierId, BigDecimal caseQuantity, BigDecimal unitCostPerCase,
                                        UUID lineTaxCode) throws Exception {
        MvcResult result = postJson(PURCHASE_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","supplierId":"%s",
                 "occurredAt":"2026-09-20T10:00:00Z","memo":"t",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":%s,"unitCost":%s,%s}]}
                """.formatted(organization, branch, supplierId, product, caseUom, caseQuantity,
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
                {"purchaseOrderId":"%s","warehouseId":"%s","occurredAt":"2026-09-20T11:00:00Z","memo":"t",
                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":%s,"unitCost":%s}]}
                """.formatted(purchaseOrderId, warehouse, purchaseOrderLineId, caseUom, caseQuantity,
                unitCostPerCase));
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result);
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
        assertThat(receiptLine.get("quantity").decimalValue()).isEqualByComparingTo("120");
        assertThat(receiptLine.get("unitCost").decimalValue()).isEqualByComparingTo("100.0000");
        UUID batchId = UUID.fromString(receiptLine.get("batchId").stringValue());
        // Day-lot derivation: no batchNo was supplied.
        assertThat(jdbc.queryForObject("select batch_no from inventory.batch where id = ?",
                String.class, batchId)).startsWith("LOT-20260920");
        assertThat(jdbc.queryForObject(
                "select quantity_on_hand from inventory.stock_balance where warehouse_id = ? and product_id = ? and batch_id = ?",
                BigDecimal.class, warehouse, product, batchId)).isEqualByComparingTo("120");

        JsonNode order2 = body(perform(get(PURCHASE_ORDERS + "/" + orderId)).andReturn());
        assertThat(order2.get("status").stringValue()).isEqualTo("RECEIVED");

        assertThat(ledger.accountBalance(grniAccount, null)).isEqualByComparingTo("-12000.0000");
        assertThat(ledger.accountBalance(inventoryAccount, null)).isEqualByComparingTo("12000.0000");

        UUID goodsReceiptLineId = UUID.fromString(receiptLine.get("id").stringValue());
        MvcResult invoiceResult = postJson(SUPPLIER_INVOICES, key(), """
                {"organizationId":"%s","branchId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                 "invoiceDate":"2026-09-21","occurredAt":"2026-09-21T09:00:00Z","memo":"t",
                 "lines":[{"goodsReceiptLineId":"%s","quantity":120,"unitCost":100.0000,"taxCodeId":"%s"}]}
                """.formatted(organization, branch, vatSupplier, unique("BILL"), goodsReceiptLineId, taxCode));
        assertThat(invoiceResult.getResponse().getStatus()).isEqualTo(201);
        JsonNode invoice = body(invoiceResult);
        // dueDate omitted -> derived from the supplier's own 30-day terms.
        assertThat(invoice.get("dueDate").stringValue()).isEqualTo("2026-10-21");
        assertThat(invoice.get("lines").get(0).get("taxAmount").decimalValue()).isEqualByComparingTo("1800.0000");

        // GRNI fully cleared: credited 12000 at receipt, debited 12000 by this exactly-matched invoice.
        assertThat(ledger.accountBalance(grniAccount, null)).isEqualByComparingTo("0.0000");
        assertThat(ledger.accountBalance(vatInputAccount, null)).isEqualByComparingTo("1800.0000");
        assertThat(ledger.accountBalance(apControlAccount, null)).isEqualByComparingTo("-13800.0000");

        MvcResult paymentResult = postJson(SUPPLIER_PAYMENTS, key(), """
                {"organizationId":"%s","branchId":"%s","supplierId":"%s","amount":13800.0000,
                 "paymentMethod":"BANK_TRANSFER","occurredAt":"2026-09-25T09:00:00Z","memo":"t"}
                """.formatted(organization, branch, vatSupplier));
        assertThat(paymentResult.getResponse().getStatus()).isEqualTo(201);

        assertThat(ledger.accountBalance(apControlAccount, null)).isEqualByComparingTo("0.0000");
        assertThat(ledger.accountBalance(bankAccount, null)).isEqualByComparingTo("-13800.0000");

        assertThat(ledger.trialBalance(organization, null, null).stream()
                        .map(row -> row.net()).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("direct purchase posts Dr Inventory / Cr Cash — no GRNI, no AP, no VAT")
    void directPurchaseGoldenPath() throws Exception {
        BigDecimal inventoryBefore = ledger.accountBalance(inventoryAccount, null);
        BigDecimal cashBefore = ledger.accountBalance(cashAccount, null);

        MvcResult result = postJson(DIRECT_PURCHASES, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","supplierId":"%s",
                 "paymentMethod":"CASH","occurredAt":"2026-09-20T10:00:00Z","memo":"t",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":24,"unitCost":50.0000}]}
                """.formatted(organization, branch, warehouse, noBinSupplier, product, baseUom));
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode purchase = body(result);
        assertThat(purchase.get("lines").get(0).get("quantity").decimalValue()).isEqualByComparingTo("24");

        assertThat(ledger.accountBalance(inventoryAccount, null))
                .isEqualByComparingTo(inventoryBefore.add(new BigDecimal("1200.0000")));
        assertThat(ledger.accountBalance(cashAccount, null))
                .isEqualByComparingTo(cashBefore.subtract(new BigDecimal("1200.0000")));
        // No GRNI, no AP, no VAT ever touched by this document type.
        assertThat(ledger.accountBalance(grniAccount, null)).isEqualByComparingTo("0.0000");
        assertThat(ledger.accountBalance(apControlAccount, null)).isEqualByComparingTo("0.0000");
        assertThat(ledger.accountBalance(vatInputAccount, null)).isEqualByComparingTo("0.0000");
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
                    {"purchaseOrderId":"%s","warehouseId":"%s","occurredAt":"2026-09-20T11:00:00Z","memo":"t",
                     "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":11,"unitCost":100.0000}]}
                    """.formatted(orderId, warehouse, lineId, caseUom));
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
                    {"organizationId":"%s","branchId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                     "invoiceDate":"2026-09-21","dueDate":"2026-10-21","occurredAt":"2026-09-21T09:00:00Z",
                     "lines":[{"goodsReceiptLineId":"%s","quantity":12,"unitCost":11.0000}]}
                    """.formatted(organization, branch, vatSupplier, unique("BILL"), grnLineId));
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
                    {"organizationId":"%s","branchId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                     "invoiceDate":"2026-09-21","dueDate":"2026-10-21","occurredAt":"2026-09-21T09:00:00Z",
                     "lines":[{"goodsReceiptLineId":"%s","quantity":13,"unitCost":10.0000}]}
                    """.formatted(organization, branch, vatSupplier, unique("BILL"), grnLineId));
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
                    {"organizationId":"%s","branchId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                     "invoiceDate":"2026-09-21","dueDate":"2026-10-21","occurredAt":"2026-09-21T09:00:00Z",
                     "lines":[{"goodsReceiptLineId":"%s","quantity":12,"unitCost":10.0000,"taxCodeId":"%s"}]}
                    """.formatted(organization, branch, noBinSupplier, unique("BILL"), grnLineId, taxCode));
            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(result).get("code").stringValue()).isEqualTo("PURCHASING.VAT_REQUIRES_SUPPLIER_BIN");
        }

        @Test
        @DisplayName("invoicing a GRN line against a different supplier than its own receipt is refused")
        void wrongSupplierInvoiceLineRejected() throws Exception {
            JsonNode order = createPurchaseOrder(vatSupplier, BigDecimal.ONE, new BigDecimal("120.0000"), null);
            UUID orderId = UUID.fromString(order.get("id").stringValue());
            UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
            approve(orderId);
            JsonNode receipt = receive(orderId, lineId, BigDecimal.ONE, new BigDecimal("120.0000"));
            UUID grnLineId = UUID.fromString(receipt.get("lines").get(0).get("id").stringValue());

            MvcResult result = postJson(SUPPLIER_INVOICES, key(), """
                    {"organizationId":"%s","branchId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                     "invoiceDate":"2026-09-21","dueDate":"2026-10-21","occurredAt":"2026-09-21T09:00:00Z",
                     "lines":[{"goodsReceiptLineId":"%s","quantity":12,"unitCost":10.0000}]}
                    """.formatted(organization, branch, noBinSupplier, unique("BILL"), grnLineId));
            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(result).get("code").stringValue()).isEqualTo("PURCHASING.INVOICE_LINE_WRONG_SUPPLIER");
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
                    {"organizationId":"%s","branchId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                     "invoiceDate":"2026-09-21","dueDate":"2026-10-21","occurredAt":"2026-09-21T09:00:00Z",
                     "lines":[{"goodsReceiptLineId":"%s","quantity":12,"unitCost":10.0000}]}
                    """.formatted(organization, branch, vatSupplier, supplierInvoiceNo, grnLineId));
            assertThat(first.getResponse().getStatus()).isEqualTo(201);

            MvcResult second = postJson(SUPPLIER_INVOICES, key(), """
                    {"organizationId":"%s","branchId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                     "invoiceDate":"2026-09-21","dueDate":"2026-10-21","occurredAt":"2026-09-21T09:00:00Z",
                     "lines":[{"goodsReceiptLineId":"%s","quantity":12,"unitCost":10.0000}]}
                    """.formatted(organization, branch, vatSupplier, supplierInvoiceNo, grnLineId));
            assertThat(second.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(second).get("code").stringValue())
                    .isEqualTo("PURCHASING.DUPLICATE_SUPPLIER_INVOICE_NO");
        }

        @Test
        @DisplayName("the Idempotency-Key header is required on create")
        void missingIdempotencyKeyIs428() throws Exception {
            MvcResult result = postJson(PURCHASE_ORDERS, null, """
                    {"organizationId":"%s","branchId":"%s","supplierId":"%s",
                     "occurredAt":"2026-09-20T10:00:00Z",
                     "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitCost":100.0000}]}
                    """.formatted(organization, branch, vatSupplier, product, caseUom));
            assertThat(result.getResponse().getStatus()).isEqualTo(428);
        }
    }

    @Test
    @DisplayName("replaying the same Idempotency-Key on create returns the stored order, creates nothing")
    void replayCreatesNothing() throws Exception {
        String idempotencyKey = key();
        String body = """
                {"organizationId":"%s","branchId":"%s","supplierId":"%s",
                 "occurredAt":"2026-09-20T10:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitCost":100.0000}]}
                """.formatted(organization, branch, vatSupplier, product, caseUom);

        String firstId = body(postJson(PURCHASE_ORDERS, idempotencyKey, body)).get("id").stringValue();
        MvcResult replay = postJson(PURCHASE_ORDERS, idempotencyKey, body);

        assertThat(replay.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(replay).get("id").stringValue()).isEqualTo(firstId);
        assertThat(jdbc.queryForObject(
                "select count(*) from purchasing.purchase_order where organization_id = ? and supplier_id = ?",
                Integer.class, organization, vatSupplier)).isEqualTo(1);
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
                "select quantity_on_hand from inventory.stock_balance where warehouse_id = ? and product_id = ? and batch_id = ?",
                BigDecimal.class, warehouse, product, batchId)).isEqualByComparingTo("120");

        MvcResult reversed = perform(post(GOODS_RECEIPTS + "/" + receiptId + "/reverse")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(reversed.getResponse().getStatus()).isEqualTo(201);
        JsonNode mirror = body(reversed);
        assertThat(mirror.get("reversalOfId").stringValue()).isEqualTo(receiptId.toString());
        assertThat(mirror.get("lines").get(0).get("quantity").decimalValue()).isEqualByComparingTo("-120");

        assertThat(jdbc.queryForObject(
                "select quantity_on_hand from inventory.stock_balance where warehouse_id = ? and product_id = ? and batch_id = ?",
                BigDecimal.class, warehouse, product, batchId)).isEqualByComparingTo("0");
        assertThat(ledger.accountBalance(grniAccount, null)).isEqualByComparingTo("0.0000");

        JsonNode orderAfterReversal = body(perform(get(PURCHASE_ORDERS + "/" + orderId)).andReturn());
        assertThat(orderAfterReversal.get("lines").get(0).get("receivedQuantity").decimalValue())
                .isEqualByComparingTo("0");
        assertThat(orderAfterReversal.get("status").stringValue()).isEqualTo("APPROVED");

        MvcResult secondReverse = perform(post(GOODS_RECEIPTS + "/" + receiptId + "/reverse")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(secondReverse.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(secondReverse).get("code").stringValue())
                .isEqualTo("PURCHASING.GOODS_RECEIPT_ALREADY_REVERSED");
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
                {"purchaseOrderId":"%s","warehouseId":"%s","occurredAt":"2026-09-20T11:00:00Z",
                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":1,"unitCost":120.0000}]}
                """.formatted(orderId, warehouse, lineId, caseUom));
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
}
