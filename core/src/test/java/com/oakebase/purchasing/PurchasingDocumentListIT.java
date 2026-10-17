package com.oakebase.purchasing;

import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.StatementCount;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import jakarta.persistence.EntityManagerFactory;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Core plan 18e-2: goods receipts, supplier invoices, supplier payments and direct purchases can
 * be listed — newest first, filtered, paged with the shared cursor, each row carrying the codes and
 * names it references and (invoices, direct purchases) its live payment status, at a cost that does
 * not grow with the page.
 *
 * <p>Seeded through the real purchasing flows in a company created over HTTP (default chart), an
 * hour apart: PO → receipt → invoice (500) part-paid 200; an unpaid direct purchase from a second
 * supplier; a direct purchase paid in full.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("purchasing document lists")
class PurchasingDocumentListIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private String bearer;
    private UUID org;
    private UUID farm;
    private UUID dairy;
    private String productCode;
    private String uomCode;
    private final Instant base = Instant.now().minus(6, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
    private JsonNode order;
    private JsonNode receipt;
    private JsonNode invoice;
    private JsonNode invoicePayment;
    private JsonNode unpaidPurchase;
    private JsonNode paidPurchase;
    private JsonNode purchasePayment;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    private String at(int hours) {
        return base.plus(hours, ChronoUnit.HOURS).toString();
    }

    @BeforeEach
    void seed() throws Exception {
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        org = id(send(post("/api/v1/organizations"), """
                {"code":"%s","name":"Buy Co"}""".formatted(unique("BUY"))), "id");
        UUID location = TestIdentities.locationOf(jdbc, "STORE", org, "HQ", "HQ", null, false);
        UUID stockLocation = TestIdentities.locationOf(jdbc, "WAREHOUSE", org, "MAIN", "Main", null, false);
        uomCode = unique("L");
        UUID uom = insert("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre')", uomCode);
        productCode = unique("MILK");
        UUID product = insert("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Raw Milk', ?)",
                org, productCode, uom);
        farm = insert("INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, 'FARM', 'Green Farm')", org);
        dairy = insert("INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, 'DAIRY', 'Dairy Coop')", org);

        order = send(post("/api/v1/purchase-orders").header("Idempotency-Key", key()), """
                {"organizationId":"%s","supplierId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":10,"unitCost":50.0000}]}"""
                .formatted(org, farm, at(0), product, uom));
        String orderId = order.get("id").stringValue();
        MvcResult approved = mvc.perform(post("/api/v1/purchase-orders/" + orderId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", key())).andReturn();
        assertThat(approved.getResponse().getStatus()).isEqualTo(200);
        receipt = send(post("/api/v1/goods-receipts").header("Idempotency-Key", key()), """
                {"purchaseOrderId":"%s","locationId":"%s","occurredAt":"%s",
                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":10,"unitCost":50.0000}]}"""
                .formatted(orderId, stockLocation, at(0), order.get("lines").get(0).get("id").stringValue(), uom));
        invoice = send(post("/api/v1/supplier-invoices").header("Idempotency-Key", key()), """
                {"organizationId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                 "invoiceDate":"%s","dueDate":"%s","occurredAt":"%s",
                 "lines":[{"goodsReceiptLineId":"%s","quantity":10,"unitCost":50.0000}]}"""
                .formatted(org, farm, unique("BILL"), at(1).substring(0, 10), at(1).substring(0, 10), at(1),
                        receipt.get("lines").get(0).get("id").stringValue()));
        invoicePayment = pay(location, farm, "200.0000", "SUPPLIER_INVOICE", invoice, at(2));
        unpaidPurchase = directPurchase(location, stockLocation, dairy, product, uom, "4", at(3));
        paidPurchase = directPurchase(location, stockLocation, farm, product, uom, "2", at(4));
        purchasePayment = pay(location, farm, "50.0000", "DIRECT_PURCHASE", paidPurchase, at(5));
    }

    private JsonNode directPurchase(UUID location, UUID stockLocation, UUID supplier, UUID product, UUID uom,
                                    String quantity, String when) throws Exception {
        return send(post("/api/v1/direct-purchases").header("Idempotency-Key", key()), """
                {"organizationId":"%s","locationId":"%s","supplierId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":%s,"unitCost":25.0000}]}"""
                .formatted(org, stockLocation, supplier, when, product, uom, quantity));
    }

    private JsonNode pay(UUID location, UUID supplier, String amount, String type, JsonNode document, String when)
            throws Exception {
        return send(post("/api/v1/supplier-payments").header("Idempotency-Key", key()), """
                {"organizationId":"%s","supplierId":"%s","amount":%s,"paymentMethod":"CASH",
                 "occurredAt":"%s","paidDocumentType":"%s","paidDocumentId":"%s"}"""
                .formatted(org, supplier, amount, when, type, document.get("id").stringValue()));
    }

    // ---------------------------------------------------------------- helpers

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private JsonNode send(MockHttpServletRequestBuilder request, String body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, bearer).contentType(MediaType.APPLICATION_JSON).content(body);
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode list(String path, String bearerToken, String... params) throws Exception {
        MockHttpServletRequestBuilder request = get(path).header(HttpHeaders.AUTHORIZATION, bearerToken);
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        return json.readTree(result.getResponse().getContentAsString());
    }

    /** Every item across every page at {@code limit=1}, in the order served. */
    private List<JsonNode> walk(String path, String... filters) throws Exception {
        List<JsonNode> items = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            List<String> params = new ArrayList<>(List.of("organizationId", org.toString(), "limit", "1"));
            params.addAll(List.of(filters));
            if (cursor != null) {
                params.addAll(List.of("cursor", cursor));
            }
            JsonNode page = list(path, bearer, params.toArray(String[]::new));
            page.get("items").forEach(items::add);
            cursor = page.get("nextCursor").isNull() ? null : page.get("nextCursor").stringValue();
            assertThat(++pages).isLessThan(10);
        } while (cursor != null);
        return items;
    }

    private static List<String> ids(List<JsonNode> items) {
        return items.stream().map(i -> i.get("id").stringValue()).toList();
    }

    private static String idOf(JsonNode document) {
        return document.get("id").stringValue();
    }

    private UUID insert(String sql, Object... args) {
        return jdbc.queryForObject(sql + " RETURNING id", UUID.class, args);
    }

    private static UUID id(JsonNode node, String field) {
        return UUID.fromString(node.get(field).stringValue());
    }

    // ---------------------------------------------------------------- the lists

    @Test
    @DisplayName("goods receipts list with names, filtered by purchase order and supplier")
    void goodsReceipts() throws Exception {
        List<JsonNode> receipts = walk("/api/v1/goods-receipts");
        assertThat(ids(receipts)).containsExactly(idOf(receipt));
        JsonNode first = receipts.getFirst();
        assertThat(first.get("supplierName").stringValue()).isEqualTo("Green Farm");
        assertThat(first.get("location").get("code").stringValue()).isEqualTo("MAIN");
        assertThat(first.get("lines").get(0).get("productCode").stringValue()).isEqualTo(productCode);
        assertThat(first.get("lines").get(0).get("uomCode").stringValue()).isEqualTo(uomCode);

        assertThat(ids(walk("/api/v1/goods-receipts", "purchaseOrderId", idOf(order)))).containsExactly(idOf(receipt));
        assertThat(walk("/api/v1/goods-receipts", "supplierId", dairy.toString())).isEmpty();
    }

    @Test
    @DisplayName("goods receipts say how much is billed and whether anything is left to invoice; the list filters on it (shared board F-006)")
    void receiptsCarryInvoiceStatus() throws Exception {
        UUID location = jdbc.queryForObject("SELECT id FROM organization.location WHERE organization_id = ? AND code = 'HQ'", UUID.class, org);
        UUID stockLocation = jdbc.queryForObject("SELECT id FROM organization.location WHERE organization_id = ? AND code = 'MAIN'", UUID.class, org);
        UUID product = jdbc.queryForObject("SELECT id FROM catalog.product WHERE organization_id = ?", UUID.class, org);
        UUID uom = jdbc.queryForObject("SELECT base_uom_id FROM catalog.product WHERE id = ?", UUID.class, product);
        JsonNode po = send(post("/api/v1/purchase-orders").header("Idempotency-Key", key()), """
                {"organizationId":"%s","supplierId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":9,"unitCost":50.0000}]}"""
                .formatted(org, farm, at(5), product, uom));
        String poId = po.get("id").stringValue();
        String poLine = po.get("lines").get(0).get("id").stringValue();
        mvc.perform(post("/api/v1/purchase-orders/" + poId + "/approve").header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", key())).andReturn();
        JsonNode part = receive(poId, poLine, stockLocation, uom, 4, 6);
        JsonNode plain = receive(poId, poLine, stockLocation, uom, 3, 7);
        JsonNode reversed = receive(poId, poLine, stockLocation, uom, 2, 8);
        JsonNode reversal = send(post("/api/v1/goods-receipts/" + idOf(reversed) + "/reverse").header("Idempotency-Key", key()),
                "{\"occurredAt\":\"%s\"}".formatted(at(9)));
        send(post("/api/v1/supplier-invoices").header("Idempotency-Key", key()), """
                {"organizationId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                 "invoiceDate":"%s","dueDate":"%s","occurredAt":"%s",
                 "lines":[{"goodsReceiptLineId":"%s","quantity":3,"unitCost":50.0000}]}"""
                .formatted(org, farm, unique("BILL"), at(10).substring(0, 10), at(10).substring(0, 10), at(10),
                        part.get("lines").get(0).get("id").stringValue()));

        // A reversed receipt, and the reversal itself, can never be billed (as on the sales side).
        for (JsonNode unbillable : List.of(reversed, reversal)) {
            MvcResult refused = mvc.perform(post("/api/v1/supplier-invoices").header(HttpHeaders.AUTHORIZATION, bearer)
                    .header("Idempotency-Key", key()).contentType(MediaType.APPLICATION_JSON).content("""
                    {"organizationId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                     "invoiceDate":"%s","dueDate":"%s","occurredAt":"%s",
                     "lines":[{"goodsReceiptLineId":"%s","quantity":2,"unitCost":50.0000}]}"""
                    .formatted(org, farm, unique("BILL"), at(10).substring(0, 10), at(10).substring(0, 10), at(10),
                            unbillable.get("lines").get(0).get("id").stringValue()))).andReturn();
            assertThat(refused.getResponse().getStatus()).isEqualTo(409);
            assertThat(json.readTree(refused.getResponse().getContentAsString()).get("code").stringValue())
                    .isEqualTo("PURCHASING.GRN_LINE_NOT_INVOICEABLE");
        }
        Map<String, JsonNode> byId = new java.util.HashMap<>();
        walk("/api/v1/goods-receipts").forEach(r -> byId.put(idOf(r), r));
        assertThat(byId.get(idOf(receipt)).get("invoiceStatus").stringValue()).isEqualTo("INVOICED");
        assertThat(byId.get(idOf(receipt)).get("lines").get(0).get("billedQuantity").asDecimal()).isEqualByComparingTo("10");
        assertThat(byId.get(idOf(part)).get("invoiceStatus").stringValue()).isEqualTo("PARTIALLY_INVOICED");
        assertThat(byId.get(idOf(part)).get("lines").get(0).get("billedQuantity").asDecimal()).isEqualByComparingTo("3");
        assertThat(byId.get(idOf(plain)).get("invoiceStatus").stringValue()).isEqualTo("NOT_INVOICED");
        assertThat(byId.get(idOf(reversed)).get("invoiceStatus").stringValue()).isEqualTo("NOT_BILLABLE");
        assertThat(byId.get(idOf(reversal)).get("invoiceStatus").stringValue()).isEqualTo("NOT_BILLABLE");

        for (String state : List.of("INVOICED", "PARTIALLY_INVOICED", "NOT_INVOICED", "NOT_BILLABLE")) {
            List<String> expected = byId.values().stream().filter(r -> state.equals(r.get("invoiceStatus").stringValue()))
                    .map(PurchasingDocumentListIT::idOf).sorted().toList();
            assertThat(ids(walk("/api/v1/goods-receipts", "invoiceStatus", state)).stream().sorted().toList())
                    .as(state).isEqualTo(expected).isNotEmpty();
        }
        assertThat(ids(walk("/api/v1/goods-receipts", "invoiceStatus", "NOT_INVOICED", "invoiceStatus", "PARTIALLY_INVOICED"))
                .stream().sorted().toList()).isEqualTo(List.of(idOf(part), idOf(plain)).stream().sorted().toList());
    }

    private JsonNode receive(String poId, String poLine, UUID stockLocation, UUID uom, int quantity, int hour) throws Exception {
        return send(post("/api/v1/goods-receipts").header("Idempotency-Key", key()), """
                {"purchaseOrderId":"%s","locationId":"%s","occurredAt":"%s",
                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":%d,"unitCost":50.0000}]}"""
                .formatted(poId, stockLocation, at(hour), poLine, uom, quantity));
    }

    @Test
    @DisplayName("supplier invoices carry live payment status and their lines' products")
    void supplierInvoices() throws Exception {
        List<JsonNode> invoices = walk("/api/v1/supplier-invoices");
        assertThat(ids(invoices)).containsExactly(idOf(invoice));
        JsonNode first = invoices.getFirst();
        assertThat(first.get("paymentStatus").stringValue()).isEqualTo("PARTIALLY_PAID");
        assertThat(first.get("amountOutstanding").asDecimal()).isEqualByComparingTo("300");
        assertThat(first.get("supplierCode").stringValue()).isEqualTo("FARM");
        assertThat(first.get("lines").get(0).get("productName").stringValue()).isEqualTo("Raw Milk");
    }

    @Test
    @DisplayName("supplier payments walk newest first, each naming the document it paid")
    void supplierPayments() throws Exception {
        List<JsonNode> payments = walk("/api/v1/supplier-payments");
        assertThat(ids(payments)).containsExactly(idOf(purchasePayment), idOf(invoicePayment));
        assertThat(payments.get(0).get("paidDocumentType").stringValue()).isEqualTo("DIRECT_PURCHASE");
        assertThat(payments.get(0).get("paidDocumentId").stringValue()).isEqualTo(idOf(paidPurchase));
        assertThat(payments.get(1).get("paidDocumentType").stringValue()).isEqualTo("SUPPLIER_INVOICE");
        assertThat(payments.get(1).get("paidDocumentId").stringValue()).isEqualTo(idOf(invoice));
    }

    @Test
    @DisplayName("supplier invoices and direct purchases filter by payment status (shared board F-005)")
    void filterByPaymentStatus() throws Exception {
        assertThat(ids(walk("/api/v1/supplier-invoices", "paymentStatus", "PARTIALLY_PAID"))).containsExactly(idOf(invoice));
        assertThat(walk("/api/v1/supplier-invoices", "paymentStatus", "PAID")).isEmpty();
        assertThat(ids(walk("/api/v1/supplier-invoices", "paymentStatus", "UNPAID", "paymentStatus", "PARTIALLY_PAID")))
                .containsExactly(idOf(invoice));

        assertThat(ids(walk("/api/v1/direct-purchases", "paymentStatus", "UNPAID"))).containsExactly(idOf(unpaidPurchase));
        assertThat(ids(walk("/api/v1/direct-purchases", "paymentStatus", "PAID"))).containsExactly(idOf(paidPurchase));
        assertThat(ids(walk("/api/v1/direct-purchases", "paymentStatus", "PAID", "paymentStatus", "UNPAID")))
                .containsExactly(idOf(paidPurchase), idOf(unpaidPurchase));
    }

    @Test
    @DisplayName("direct purchases walk newest first with live payment status, filterable by supplier")
    void directPurchases() throws Exception {
        List<JsonNode> purchases = walk("/api/v1/direct-purchases");
        assertThat(ids(purchases)).containsExactly(idOf(paidPurchase), idOf(unpaidPurchase));
        assertThat(purchases.get(0).get("paymentStatus").stringValue()).isEqualTo("PAID");
        assertThat(purchases.get(1).get("paymentStatus").stringValue()).isEqualTo("UNPAID");
        assertThat(purchases.get(1).get("supplierName").stringValue()).isEqualTo("Dairy Coop");
        assertThat(purchases.get(1).get("lines").get(0).get("uomCode").stringValue()).isEqualTo(uomCode);

        assertThat(ids(walk("/api/v1/direct-purchases", "supplierId", dairy.toString())))
                .containsExactly(idOf(unpaidPurchase));
        assertThat(ids(walk("/api/v1/direct-purchases", "from", at(4), "to", at(4))))
                .containsExactly(idOf(paidPurchase));
    }

    // ---------------------------------------------------------------- find by number (F-009, core plan 34)

    /** A list, the document the seed made in it, and the number of that document the list searches. */
    private record Searchable(String path, JsonNode document, String number) {
    }

    private List<Searchable> searchable() {
        return List.of(
                new Searchable("/api/v1/purchase-orders", order, order.get("poNo").stringValue()),
                new Searchable("/api/v1/goods-receipts", receipt, receipt.get("grnNo").stringValue()),
                new Searchable("/api/v1/supplier-invoices", invoice, invoice.get("invoiceNo").stringValue()),
                new Searchable("/api/v1/supplier-payments", invoicePayment, invoicePayment.get("paymentNo").stringValue()),
                new Searchable("/api/v1/direct-purchases", paidPurchase, paidPurchase.get("referenceNo").stringValue()));
    }

    @Test
    @DisplayName("q finds a document by its number - whole, in any case, padded - on every purchasing list")
    void searchByNumber() throws Exception {
        for (Searchable list : searchable()) {
            assertThat(ids(walk(list.path(), "q", list.number().toLowerCase())))
                    .as(list.path() + " lower case").contains(idOf(list.document()));
            assertThat(ids(walk(list.path(), "q", " " + list.number().toUpperCase() + " ")))
                    .as(list.path() + " upper case, padded").contains(idOf(list.document()));
            assertThat(ids(walk(list.path(), "q", list.number().substring(list.number().length() - 3))))
                    .as(list.path() + " a trailing fragment").contains(idOf(list.document()));
            assertThat(walk(list.path(), "q", "no-such-document-xyz")).as(list.path() + " no match").isEmpty();
            assertThat(walk(list.path(), "q", "")).as(list.path() + " blank q is no filter")
                    .hasSameSizeAs(walk(list.path()));
        }
    }

    @Test
    @DisplayName("a supplier invoice is also found by the supplier's own invoice number")
    void supplierInvoiceFoundBySuppliersReference() throws Exception {
        String theirs = invoice.get("supplierInvoiceNo").stringValue();

        assertThat(ids(walk("/api/v1/supplier-invoices", "q", theirs.toLowerCase()))).containsExactly(idOf(invoice));
        assertThat(ids(walk("/api/v1/supplier-invoices", "q", theirs.substring(2)))).containsExactly(idOf(invoice));
    }

    @Test
    @DisplayName("q is text, never a pattern: % _ and \\ match only themselves")
    void searchTextIsNotAPattern() throws Exception {
        for (Searchable list : searchable()) {
            for (String wildcard : List.of("%", "_", "\\", "%%")) {
                assertThat(walk(list.path(), "q", wildcard)).as(list.path() + " q=" + wildcard).isEmpty();
            }
        }
    }

    @Test
    @DisplayName("purchase orders can be listed for one supplier, and q narrows with it")
    void purchaseOrdersBySupplierAndNumber() throws Exception {
        assertThat(ids(walk("/api/v1/purchase-orders", "supplierId", farm.toString()))).containsExactly(idOf(order));
        assertThat(walk("/api/v1/purchase-orders", "supplierId", dairy.toString())).isEmpty();
        assertThat(ids(walk("/api/v1/purchase-orders", "supplierId", farm.toString(), "q", order.get("poNo").stringValue())))
                .containsExactly(idOf(order));
        assertThat(walk("/api/v1/purchase-orders", "supplierId", dairy.toString(), "q", order.get("poNo").stringValue()))
                .as("a number the supplier filter excludes").isEmpty();
        assertThat(ids(walk("/api/v1/purchase-orders", "status", "RECEIVED", "q", order.get("poNo").stringValue())))
                .as("q with the status filter that already existed").containsExactly(idOf(order));
    }

    @Test
    @DisplayName("a search never reaches a document the caller's grants do not cover (rule 16)")
    void searchStaysInsideScope() throws Exception {
        String outsiderBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.account(jdbc, "outsider"));
        // Someone who may read purchasing only at ANOTHER location: a goods receipt or direct purchase made elsewhere
        // is out of their places, so its number finds nothing (organization-level documents need the organization grant).
        UUID elsewhere = TestIdentities.locationOf(jdbc, "STORE", org, "ELSE", "Elsewhere", null, false);
        UUID elsewhereReader = TestIdentities.account(jdbc, "elsewhere");
        TestIdentities.assign(jdbc, elsewhereReader,
                TestIdentities.role(jdbc, "PURR", "Purchasing Reader", org, "PURCHASING.READ"), "LOCATION", elsewhere);
        String elsewhereBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, elsewhereReader);

        for (Searchable list : searchable()) {
            // A purchase order belongs to no location: anyone who may read purchasing at any place of the company sees
            // the company's orders (the existing rule), so only the account with no grants is shut out of that list.
            List<String> readers = list.path().equals("/api/v1/purchase-orders")
                    ? List.of(outsiderBearer) : List.of(outsiderBearer, elsewhereBearer);
            for (String bearerToken : readers) {
                JsonNode page = list(list.path(), bearerToken, "organizationId", org.toString(), "q", list.number());
                assertThat(page.get("items")).as(list.path()).isEmpty();
            }
        }
    }

    // ---------------------------------------------------------------- scope, cost

    @Test
    @DisplayName("another organization's reader, or an organization that does not exist, gets an empty page (rule 16)")
    void outOfScopeIsAnEmptyPage() throws Exception {
        UUID otherOrg = TestIdentities.organization(jdbc, "OTH");
        UUID reader = TestIdentities.account(jdbc, "reader", otherOrg);
        TestIdentities.assign(jdbc, reader, TestIdentities.role(jdbc, "RD", "Reader", otherOrg, "PURCHASING.READ"),
                "ORGANIZATION", otherOrg);
        String readerBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, reader);

        for (String path : List.of("/api/v1/goods-receipts", "/api/v1/supplier-invoices",
                "/api/v1/supplier-payments", "/api/v1/direct-purchases")) {
            JsonNode foreign = list(path, readerBearer, "organizationId", org.toString());
            JsonNode nonexistent = list(path, bearer, "organizationId", UUID.randomUUID().toString());
            assertThat(foreign.get("items")).as(path).isEmpty();
            assertThat(foreign.toString()).as(path).isEqualTo(nonexistent.toString());
        }
    }

    @Test
    @DisplayName("a page of two costs the same statements as a page of one — names, lines, status and paid documents are batched")
    void pageCostDoesNotGrowWithRows() {
        for (String path : List.of("/api/v1/supplier-payments", "/api/v1/direct-purchases")) {
            long one = StatementCount.of(entityManagerFactory, () -> listQuietly(path, "1")).statements();
            long two = StatementCount.of(entityManagerFactory, () -> listQuietly(path, "2")).statements();
            assertThat(two).as(path + ": statements for 2 rows vs 1").isEqualTo(one);
        }
    }

    private JsonNode listQuietly(String path, String limit) {
        try {
            return list(path, bearer, "organizationId", org.toString(), "limit", limit);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
