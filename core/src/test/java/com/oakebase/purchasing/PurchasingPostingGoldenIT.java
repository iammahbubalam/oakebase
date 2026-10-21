package com.oakebase.purchasing;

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
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * The golden journal of the purchasing postings (core plan 43, X1c): a purchase order received, invoiced with VAT and paid
 * by bank transfer and in cash, then a direct purchase paid in cash, with the whole journal read back from raw SQL as text
 * and compared verbatim. It was recorded from the code as it stood <em>before</em> the purchasing sites were moved onto
 * account determination and it must stay green unchanged: an organization with no posting rule gets exactly the journals it
 * always got.
 *
 * <p>If this test ever needs its expectation edited, the books changed - say so in the commit, not just here.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("purchasing postings: the golden journal")
class PurchasingPostingGoldenIT extends AbstractIntegrationTest {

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
    private UUID depot;
    private UUID piece;
    private UUID caseUom;
    private UUID ghee;
    private UUID supplier;
    private UUID taxCode;

    @BeforeEach
    void seed() {
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        org = TestIdentities.organization(jdbc, "PGL");
        TestIdentities.withBooks(jdbc, org);
        TestIdentities.transitLocation(jdbc, org);
        UUID vatInput = null;
        for (String[] account : new String[][]{
                {"2050", "GRNI", "LIABILITY", "CREDIT", "GRNI"}, {"2000", "AP", "LIABILITY", "CREDIT", "AP_CONTROL"},
                {"1000", "Bank", "ASSET", "DEBIT", "BANK"}, {"1010", "Cash", "ASSET", "DEBIT", "CASH"},
                {"1400", "VAT Input", "ASSET", "DEBIT", "VAT_INPUT"}}) {
            UUID id = jdbc.queryForObject("INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, role) VALUES (?, ?, ?, ?, ?, ?) RETURNING id",
                    UUID.class, org, account[0], account[1], account[2], account[3], account[4]);
            vatInput = "VAT_INPUT".equals(account[4]) ? id : vatInput;
        }
        taxCode = jdbc.queryForObject("INSERT INTO catalog.tax_code (code, name, rate, input_account_id) VALUES (?, 'VAT 15%', 15.00, ?) RETURNING id",
                UUID.class, UniqueCode.of("VAT"), vatInput);
        unit = TestIdentities.orgUnit(jdbc, org, "U", null);
        depot = TestIdentities.location(jdbc, org, "WH", null, unit, "WAREHOUSE", "HOLD_STOCK", "RECEIVE");
        piece = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Piece') RETURNING id", UUID.class, UniqueCode.of("PC"));
        caseUom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Case of 12') RETURNING id", UUID.class, UniqueCode.of("CS"));
        ghee = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days)
                VALUES (?, ?, 'Ghee 1kg', ?, true, 30) RETURNING id""", UUID.class, org, UniqueCode.of("GHE"), piece);
        jdbc.update("INSERT INTO catalog.uom_conversion (product_id, from_uom_id, to_uom_id, factor) VALUES (?, ?, ?, 12)", ghee, caseUom, piece);
        supplier = jdbc.queryForObject("""
                INSERT INTO supplier.supplier (organization_id, code, name, bin, payment_terms_days)
                VALUES (?, ?, 'Registered Dairy Co', ?, 30) RETURNING id""", UUID.class, org, UniqueCode.of("SUP"), UniqueCode.of("BIN"));
    }

    @Test
    @DisplayName("PO -> receipt -> invoice with VAT -> bank payment -> cash payment -> direct purchase -> cash payment posts exactly this journal")
    void wholeChain() throws Exception {
        Instant when = Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        JsonNode order = json.readTree(send("/api/v1/purchase-orders", """
                {"organizationId":"%s","supplierId":"%s","occurredAt":"%s","memo":"t",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":10,"unitCost":1200,"taxCodeId":null}]}"""
                .formatted(org, supplier, when, ghee, caseUom)));
        String orderId = order.get("id").stringValue();
        String orderLine = order.get("lines").get(0).get("id").stringValue();
        send("/api/v1/purchase-orders/" + orderId + "/approve", null);
        JsonNode receipt = json.readTree(send("/api/v1/goods-receipts", """
                {"purchaseOrderId":"%s","locationId":"%s","occurredAt":"%s","memo":"t",
                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":10,"unitCost":1200}]}"""
                .formatted(orderId, depot, when, orderLine, caseUom)));
        String receiptLine = receipt.get("lines").get(0).get("id").stringValue();
        JsonNode invoice = json.readTree(send("/api/v1/supplier-invoices", """
                {"organizationId":"%s","supplierId":"%s","supplierInvoiceNo":"%s","invoiceDate":"%s","occurredAt":"%s","memo":"t",
                 "lines":[{"goodsReceiptLineId":"%s","quantity":120,"unitCost":100.0000,"taxCodeId":"%s"}]}"""
                .formatted(org, supplier, UniqueCode.of("BILL"), LocalDate.ofInstant(when, ZoneOffset.UTC), when, receiptLine, taxCode)));
        String invoiceId = invoice.get("id").stringValue();
        payment("BANK_TRANSFER", 8000, "SUPPLIER_INVOICE", invoiceId, when);
        payment("CASH", 5800, "SUPPLIER_INVOICE", invoiceId, when);
        JsonNode direct = json.readTree(send("/api/v1/direct-purchases", """
                {"organizationId":"%s","locationId":"%s","supplierId":"%s","occurredAt":"%s","memo":"t",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":24,"unitCost":50.0000}]}"""
                .formatted(org, depot, supplier, when, ghee, piece)));
        payment("CASH", 1200, "DIRECT_PURCHASE", direct.get("id").stringValue(), when);

        assertThat(journal()).containsExactlyElementsOf(WHOLE_CHAIN);
    }

    // ------------------------------------------------------------------ the recorded journal

    private static final List<String> WHOLE_CHAIN = List.of(
            "GRN | Goods receipt GRN-000001 | INVENTORY D12000.0000 C0.0000 | at=depot supplier=false | Goods receipt GRN-000001",
            "GRN | Goods receipt GRN-000001 | GRNI D0.0000 C12000.0000 | at=depot supplier=true | Goods receipt GRN-000001",
            "SUPPLIER_INVOICE | Supplier invoice INV-000001 | GRNI D12000.0000 C0.0000 | at=- supplier=false | Supplier invoice INV-000001",
            "SUPPLIER_INVOICE | Supplier invoice INV-000001 | VAT_INPUT D1800.0000 C0.0000 | at=- supplier=false | VAT input — supplier invoice INV-000001",
            "SUPPLIER_INVOICE | Supplier invoice INV-000001 | AP_CONTROL D0.0000 C13800.0000 | at=- supplier=true | Supplier invoice INV-000001",
            "PAYMENT | Payment PMT-000001 | AP_CONTROL D8000.0000 C0.0000 | at=- supplier=true | Payment PMT-000001",
            "PAYMENT | Payment PMT-000001 | BANK D0.0000 C8000.0000 | at=- supplier=false | Payment PMT-000001",
            "PAYMENT | Payment PMT-000002 | AP_CONTROL D5800.0000 C0.0000 | at=- supplier=true | Payment PMT-000002",
            "PAYMENT | Payment PMT-000002 | CASH D0.0000 C5800.0000 | at=- supplier=false | Payment PMT-000002",
            "DIRECT_PURCHASE | Direct purchase DP-000001 | INVENTORY D1200.0000 C0.0000 | at=depot supplier=false | Direct purchase DP-000001",
            "DIRECT_PURCHASE | Direct purchase DP-000001 | AP_CONTROL D0.0000 C1200.0000 | at=depot supplier=true | Direct purchase DP-000001",
            "PAYMENT | Payment PMT-000003 | AP_CONTROL D1200.0000 C0.0000 | at=- supplier=true | Payment PMT-000003",
            "PAYMENT | Payment PMT-000003 | CASH D0.0000 C1200.0000 | at=- supplier=false | Payment PMT-000003");

    // ------------------------------------------------------------------ helpers

    private void payment(String method, int amount, String paidType, String paidId, Instant when) throws Exception {
        send("/api/v1/supplier-payments", """
                {"organizationId":"%s","supplierId":"%s","amount":%s,"paymentMethod":"%s","occurredAt":"%s","memo":"t",
                 "paidDocumentType":"%s","paidDocumentId":"%s"}""".formatted(org, supplier, amount, method, when, paidType, paidId));
    }

    /** The organization's whole journal as text, in posting order. */
    private List<String> journal() {
        return jdbc.queryForList("""
                SELECT e.source_doc_type || ' | ' || coalesce(e.memo, '-') || ' | ' || coalesce(a.role, a.code) || ' D' || l.debit || ' C' || l.credit
                       || ' | at=' || coalesce((SELECT 'depot' FROM organization.location x WHERE x.id = l.location_id AND x.id = ?), '-')
                       || ' supplier=' || (l.supplier_id IS NOT NULL)
                       || coalesce(' | ' || l.description, '') AS line
                FROM accounting.journal_entry e
                JOIN accounting.journal_line l ON l.journal_entry_id = e.id
                JOIN accounting.account a ON a.id = l.account_id
                WHERE e.organization_id = ?
                ORDER BY e.created_at, e.id, l.line_no
                """, String.class, depot, org);
    }

    private String send(String path, String body) throws Exception {
        var request = post(path).header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON);
        MvcResult result = mvc.perform(body == null ? request : request.content(body)).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isLessThan(300);
        return result.getResponse().getContentAsString();
    }
}
