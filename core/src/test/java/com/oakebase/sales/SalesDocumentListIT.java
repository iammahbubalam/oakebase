package com.oakebase.sales;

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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Core plan 18e-1: deliveries, sales invoices and customer receipts can be listed — newest first,
 * filtered, paged with the shared cursor, each row carrying the codes and names it references and
 * (invoices) its live payment status, at a cost that does not grow with the page.
 *
 * <p>Seeded through the real quick-sale path in a company created over HTTP (so it has its default
 * chart): three sales an hour apart — one paid in full, one unpaid, one part-paid by a second
 * customer.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("sales document lists")
class SalesDocumentListIT extends AbstractIntegrationTest {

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
    private UUID location;
    private UUID uom;
    private UUID product;
    private UUID walkIn;
    private UUID shop;
    private String productCode;
    private String uomCode;
    private final Instant base = Instant.now().minus(3, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
    private JsonNode paidSale;
    private JsonNode unpaidSale;
    private JsonNode partPaidSale;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void seed() throws Exception {
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        org = id(send(post("/api/v1/organizations"), """
                {"code":"%s","name":"List Co"}""".formatted(unique("LST"))), "id");
        location = TestIdentities.locationOf(jdbc, "STORE", org, "HQ", "HQ", null, false);
        uomCode = unique("L");
        uom = insert("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre')", uomCode);
        productCode = unique("MILK");
        product = insert("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Fresh Milk', ?)",
                org, productCode, uom);
        jdbc.update("INSERT INTO inventory.stock_balance (location_id, product_id, quantity_on_hand, avg_unit_cost) VALUES (?, ?, 100, 50)",
                location, product);
        walkIn = insert("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, 'WALKIN', 'Walk-in')", org);
        shop = insert("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, 'SHOP1', 'Corner Shop')", org);

        paidSale = quickSale(walkIn, base, "150.0000");
        unpaidSale = quickSale(walkIn, base.plus(1, ChronoUnit.HOURS), null);
        partPaidSale = quickSale(shop, base.plus(2, ChronoUnit.HOURS), "100.0000");
    }

    /** Two litres at 75 = 150 — paid in full, not at all, or in part. */
    private JsonNode quickSale(UUID customer, Instant at, String paidNow) throws Exception {
        String payment = paidNow == null ? "" : ",\"amountPaidNow\":%s,\"paymentMethod\":\"CASH\"".formatted(paidNow);
        return send(post("/api/v1/sales-orders/quick-sale").header("Idempotency-Key", UUID.randomUUID().toString()), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":2,"unitPrice":75.0000}]%s}"""
                .formatted(org, location, customer, at, product, uom, payment));
    }

    // ---------------------------------------------------------------- helpers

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

    /** Every item across every page at {@code limit=2}, in the order served. */
    private List<JsonNode> walk(String path, String... filters) throws Exception {
        List<JsonNode> items = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            List<String> params = new ArrayList<>(List.of("organizationId", org.toString(), "limit", "2"));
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

    private UUID insert(String sql, Object... args) {
        return jdbc.queryForObject(sql + " RETURNING id", UUID.class, args);
    }

    private static UUID id(JsonNode node, String field) {
        return UUID.fromString(node.get(field).stringValue());
    }

    private static String idOf(JsonNode sale, String document) {
        return sale.get(document).get("id").stringValue();
    }

    // ---------------------------------------------------------------- deliveries

    @Test
    @DisplayName("deliveries walk newest first across pages, each row naming what it references")
    void deliveriesWalkNewestFirstWithNames() throws Exception {
        List<JsonNode> deliveries = walk("/api/v1/deliveries");

        assertThat(ids(deliveries)).containsExactly(idOf(partPaidSale, "delivery"), idOf(unpaidSale, "delivery"),
                idOf(paidSale, "delivery"));
        JsonNode first = deliveries.getFirst();
        assertThat(first.get("customerCode").stringValue()).isEqualTo("SHOP1");
        assertThat(first.get("customerName").stringValue()).isEqualTo("Corner Shop");
        assertThat(first.get("locationCode").stringValue()).isEqualTo("HQ");
        assertThat(first.has("location")).as("a sale names a location and nothing else").isFalse();
        JsonNode line = first.get("lines").get(0);
        assertThat(line.get("productCode").stringValue()).isEqualTo(productCode);
        assertThat(line.get("productName").stringValue()).isEqualTo("Fresh Milk");
        assertThat(line.get("uomCode").stringValue()).isEqualTo(uomCode);
    }

    @Test
    @DisplayName("delivery filters combine: customer, sales order, and an inclusive time window")
    void deliveryFilters() throws Exception {
        assertThat(ids(walk("/api/v1/deliveries", "customerId", walkIn.toString())))
                .containsExactly(idOf(unpaidSale, "delivery"), idOf(paidSale, "delivery"));
        assertThat(ids(walk("/api/v1/deliveries", "salesOrderId", idOf(paidSale, "order"))))
                .containsExactly(idOf(paidSale, "delivery"));
        // from/to inclusive: exactly the middle sale's instant on both ends.
        Instant middle = base.plus(1, ChronoUnit.HOURS);
        assertThat(ids(walk("/api/v1/deliveries", "from", middle.toString(), "to", middle.toString())))
                .containsExactly(idOf(unpaidSale, "delivery"));
    }

    @Test
    @DisplayName("deliveries say how much is billed and whether anything is left to invoice; the list filters on it (shared board F-006)")
    void deliveriesCarryInvoiceStatus() throws Exception {
        // Ten litres ordered; delivered in four deliveries: billed 4 of 10 (part), billed none, and one reversed.
        JsonNode order = send(post("/api/v1/sales-orders").header("Idempotency-Key", UUID.randomUUID().toString()), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":9,"unitPrice":75.0000}]}"""
                .formatted(org, location, shop, base.plus(5, ChronoUnit.HOURS), product, uom));
        String orderId = order.get("id").stringValue();
        String orderLine = order.get("lines").get(0).get("id").stringValue();
        mvc.perform(post("/api/v1/sales-orders/" + orderId + "/confirm").header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", UUID.randomUUID().toString())).andExpect(status().isOk());
        JsonNode partDelivery = deliver(orderId, orderLine, 4, 6);
        JsonNode plainDelivery = deliver(orderId, orderLine, 3, 7);
        JsonNode reversedDelivery = deliver(orderId, orderLine, 2, 8);
        JsonNode reversal = send(post("/api/v1/deliveries/" + reversedDelivery.get("id").stringValue() + "/reverse")
                .header("Idempotency-Key", UUID.randomUUID().toString()),
                "{\"occurredAt\":\"%s\"}".formatted(base.plus(9, ChronoUnit.HOURS)));
        // Bill 3 of the first delivery's 4 litres.
        send(post("/api/v1/sales-invoices").header("Idempotency-Key", UUID.randomUUID().toString()), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"%s",
                 "lines":[{"deliveryLineId":"%s","quantity":3}]}"""
                .formatted(org, location, shop, base.plus(10, ChronoUnit.HOURS),
                        partDelivery.get("lines").get(0).get("id").stringValue()));

        Map<String, JsonNode> byId = new java.util.HashMap<>();
        walk("/api/v1/deliveries").forEach(d -> byId.put(d.get("id").stringValue(), d));
        assertThat(byId.get(idOf(paidSale, "delivery")).get("invoiceStatus").stringValue()).isEqualTo("INVOICED");
        assertThat(byId.get(idOf(paidSale, "delivery")).get("lines").get(0).get("billedQuantity").asDecimal())
                .isEqualByComparingTo("2");
        JsonNode part = byId.get(partDelivery.get("id").stringValue());
        assertThat(part.get("invoiceStatus").stringValue()).isEqualTo("PARTIALLY_INVOICED");
        assertThat(part.get("lines").get(0).get("billedQuantity").asDecimal()).isEqualByComparingTo("3");
        assertThat(byId.get(plainDelivery.get("id").stringValue()).get("invoiceStatus").stringValue()).isEqualTo("NOT_INVOICED");
        assertThat(byId.get(plainDelivery.get("id").stringValue()).get("lines").get(0).get("billedQuantity").asDecimal())
                .isEqualByComparingTo("0");
        assertThat(byId.get(reversedDelivery.get("id").stringValue()).get("invoiceStatus").stringValue()).isEqualTo("NOT_BILLABLE");
        assertThat(byId.get(reversal.get("id").stringValue()).get("invoiceStatus").stringValue()).isEqualTo("NOT_BILLABLE");

        // The filter agrees with the field, state by state, and several states combine.
        for (String state : List.of("INVOICED", "PARTIALLY_INVOICED", "NOT_INVOICED", "NOT_BILLABLE")) {
            List<String> expected = byId.values().stream()
                    .filter(d -> state.equals(d.get("invoiceStatus").stringValue()))
                    .map(d -> d.get("id").stringValue()).sorted().toList();
            assertThat(ids(walk("/api/v1/deliveries", "invoiceStatus", state)).stream().sorted().toList())
                    .as(state).isEqualTo(expected).isNotEmpty();
        }
        assertThat(ids(walk("/api/v1/deliveries", "invoiceStatus", "NOT_INVOICED", "invoiceStatus", "PARTIALLY_INVOICED"))
                .stream().sorted().toList())
                .isEqualTo(List.of(partDelivery.get("id").stringValue(), plainDelivery.get("id").stringValue()).stream().sorted().toList());
    }

    private JsonNode deliver(String orderId, String orderLine, int quantity, int hour) throws Exception {
        return send(post("/api/v1/deliveries").header("Idempotency-Key", UUID.randomUUID().toString()), """
                {"salesOrderId":"%s","occurredAt":"%s","lines":[{"salesOrderLineId":"%s","quantity":%d}]}"""
                .formatted(orderId, base.plus(hour, ChronoUnit.HOURS), orderLine, quantity));
    }

    // ---------------------------------------------------------------- invoices

    @Test
    @DisplayName("sales invoices carry their live payment status: paid, unpaid, part-paid")
    void invoicesCarryPaymentStatus() throws Exception {
        List<JsonNode> invoices = walk("/api/v1/sales-invoices");

        assertThat(ids(invoices)).containsExactly(idOf(partPaidSale, "invoice"), idOf(unpaidSale, "invoice"),
                idOf(paidSale, "invoice"));
        Map<String, JsonNode> byId = new java.util.HashMap<>();
        invoices.forEach(i -> byId.put(i.get("id").stringValue(), i));
        assertThat(byId.get(idOf(paidSale, "invoice")).get("paymentStatus").stringValue()).isEqualTo("PAID");
        assertThat(byId.get(idOf(unpaidSale, "invoice")).get("paymentStatus").stringValue()).isEqualTo("UNPAID");
        JsonNode partPaid = byId.get(idOf(partPaidSale, "invoice"));
        assertThat(partPaid.get("paymentStatus").stringValue()).isEqualTo("PARTIALLY_PAID");
        assertThat(partPaid.get("amountOutstanding").asDecimal()).isEqualByComparingTo("50");
        assertThat(partPaid.get("customerName").stringValue()).isEqualTo("Corner Shop");
        assertThat(partPaid.get("lines").get(0).get("productCode").stringValue()).isEqualTo(productCode);

        assertThat(ids(walk("/api/v1/sales-invoices", "customerId", shop.toString())))
                .containsExactly(idOf(partPaidSale, "invoice"));
    }

    @Test
    @DisplayName("sales invoices filter by payment status, repeatable, paging through the short pages (shared board F-005)")
    void invoicesFilterByPaymentStatus() throws Exception {
        assertThat(ids(walk("/api/v1/sales-invoices", "paymentStatus", "PAID")))
                .containsExactly(idOf(paidSale, "invoice"));
        // "Still owed": two statuses at once, oldest-first order preserved (newest first, as the list is).
        assertThat(ids(walk("/api/v1/sales-invoices", "paymentStatus", "UNPAID", "paymentStatus", "PARTIALLY_PAID")))
                .containsExactly(idOf(partPaidSale, "invoice"), idOf(unpaidSale, "invoice"));
        // Combines with the list's other filters; a status nobody has is an empty list, not an error.
        assertThat(ids(walk("/api/v1/sales-invoices", "paymentStatus", "UNPAID", "customerId", shop.toString())))
                .isEmpty();
        assertThat(ids(walk("/api/v1/sales-invoices", "paymentStatus", "PAID", "customerId", walkIn.toString())))
                .containsExactly(idOf(paidSale, "invoice"));
    }

    // ---------------------------------------------------------------- receipts

    @Test
    @DisplayName("customer receipts name the invoice each one paid")
    void receiptsNameThePaidInvoice() throws Exception {
        List<JsonNode> receipts = walk("/api/v1/customer-receipts");

        assertThat(ids(receipts)).containsExactly(idOf(partPaidSale, "receipt"), idOf(paidSale, "receipt"));
        assertThat(receipts.getFirst().get("paidDocumentId").stringValue()).isEqualTo(idOf(partPaidSale, "invoice"));
        assertThat(receipts.getFirst().get("paidDocumentType").stringValue()).isEqualTo("SALES_INVOICE");
        assertThat(receipts.getFirst().get("customerCode").stringValue()).isEqualTo("SHOP1");
        assertThat(receipts.getLast().get("paidDocumentId").stringValue()).isEqualTo(idOf(paidSale, "invoice"));
    }

    // ---------------------------------------------------------------- find by number (F-009, core plan 34)

    /** Every list that takes {@code ?q=}: its path, the response field holding the number, and the sale's document. */
    private record Searchable(String path, String numberField, String document) {
    }

    private static final List<Searchable> SEARCHABLE = List.of(
            new Searchable("/api/v1/sales-orders", "orderNo", "order"),
            new Searchable("/api/v1/deliveries", "deliveryNo", "delivery"),
            new Searchable("/api/v1/sales-invoices", "invoiceNo", "invoice"),
            new Searchable("/api/v1/customer-receipts", "receiptNo", "receipt"));

    private String numberOf(Searchable list, JsonNode sale) throws Exception {
        for (JsonNode item : walk(list.path())) {
            if (item.get("id").stringValue().equals(idOf(sale, list.document()))) {
                return item.get(list.numberField()).stringValue();
            }
        }
        throw new AssertionError("no " + list.document() + " in " + list.path());
    }

    @Test
    @DisplayName("q finds a document by its number - whole, a fragment, in any case - on every sales list")
    void searchByNumber() throws Exception {
        for (Searchable list : SEARCHABLE) {
            String number = numberOf(list, paidSale);
            String fragment = number.substring(number.length() - 3);

            assertThat(ids(walk(list.path(), "q", number.toLowerCase())))
                    .as(list.path() + " whole number, lower case").containsExactly(idOf(paidSale, list.document()));
            assertThat(ids(walk(list.path(), "q", number.toUpperCase())))
                    .as(list.path() + " whole number, upper case").containsExactly(idOf(paidSale, list.document()));
            assertThat(ids(walk(list.path(), "q", "  " + fragment + " ")))
                    .as(list.path() + " a trailing fragment, padded").contains(idOf(paidSale, list.document()));
            assertThat(walk(list.path(), "q", "no-such-document-xyz")).as(list.path() + " no match").isEmpty();
            assertThat(walk(list.path(), "q", "")).as(list.path() + " blank q is no filter")
                    .hasSameSizeAs(walk(list.path()));
        }
    }

    @Test
    @DisplayName("q is text, never a pattern: % _ and \\ match only themselves")
    void searchTextIsNotAPattern() throws Exception {
        for (Searchable list : SEARCHABLE) {
            for (String wildcard : List.of("%", "_", "\\", "%%", "S_")) {
                assertThat(walk(list.path(), "q", wildcard)).as(list.path() + " q=" + wildcard).isEmpty();
            }
        }
    }

    @Test
    @DisplayName("q too long is 400, and q pages with the cursor like any other filter")
    void searchLimitsAndPaging() throws Exception {
        MvcResult tooLong = mvc.perform(get("/api/v1/deliveries").header(HttpHeaders.AUTHORIZATION, bearer)
                .param("organizationId", org.toString()).param("q", "x".repeat(101))).andReturn();
        assertThat(tooLong.getResponse().getStatus()).isEqualTo(400);

        // The longest prefix all three numbers share matches all three: two pages at limit 2, no repeat, no gap.
        List<String> numbers = new ArrayList<>();
        for (JsonNode item : walk("/api/v1/deliveries")) {
            numbers.add(item.get("deliveryNo").stringValue());
        }
        String common = numbers.getFirst();
        for (String number : numbers) {
            while (!number.startsWith(common)) {
                common = common.substring(0, common.length() - 1);
            }
        }
        assertThat(common).isNotEmpty();
        assertThat(ids(walk("/api/v1/deliveries", "q", common)))
                .containsExactly(idOf(partPaidSale, "delivery"), idOf(unpaidSale, "delivery"), idOf(paidSale, "delivery"));
    }

    @Test
    @DisplayName("q narrows with the other filters, and sales orders can be listed for one customer")
    void searchCombinesWithOtherFilters() throws Exception {
        String shopOrder = numberOf(SEARCHABLE.getFirst(), partPaidSale);
        String walkInOrder = numberOf(SEARCHABLE.getFirst(), paidSale);

        assertThat(ids(walk("/api/v1/sales-orders", "customerId", shop.toString())))
                .containsExactly(idOf(partPaidSale, "order"));
        assertThat(ids(walk("/api/v1/sales-orders", "customerId", walkIn.toString())))
                .containsExactly(idOf(unpaidSale, "order"), idOf(paidSale, "order"));
        assertThat(walk("/api/v1/sales-orders", "customerId", shop.toString(), "q", walkInOrder))
                .as("a number the customer filter excludes").isEmpty();
        assertThat(ids(walk("/api/v1/sales-orders", "customerId", shop.toString(), "q", shopOrder)))
                .containsExactly(idOf(partPaidSale, "order"));
    }

    @Test
    @DisplayName("a search never reaches a document the caller's grants do not cover (rule 16)")
    void searchStaysInsideScope() throws Exception {
        UUID outsider = TestIdentities.account(jdbc, "outsider");
        String outsiderBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, outsider);

        // Someone who may read sales only at ANOTHER location of the same company: the places the grant covers narrow
        // the search, so the number of a document at HQ finds nothing for them.
        UUID elsewhere = TestIdentities.locationOf(jdbc, "STORE", org, "ELSE", "Elsewhere", null, false);
        UUID elsewhereReader = TestIdentities.account(jdbc, "elsewhere");
        TestIdentities.assign(jdbc, elsewhereReader, TestIdentities.role(jdbc, "SALR", "Sales Reader", org, "SALES.READ"),
                "LOCATION", elsewhere);
        String elsewhereBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, elsewhereReader);

        for (Searchable list : SEARCHABLE) {
            String number = numberOf(list, paidSale);
            for (String bearerToken : List.of(outsiderBearer, elsewhereBearer)) {
                JsonNode page = list(list.path(), bearerToken, "organizationId", org.toString(), "q", number);
                assertThat(page.get("items")).as(list.path()).isEmpty();
            }
        }
    }

    // ---------------------------------------------------------------- scope, cost, cursor

    @Test
    @DisplayName("another organization's reader, or an organization that does not exist, gets an empty page (rule 16)")
    void outOfScopeIsAnEmptyPage() throws Exception {
        UUID otherOrg = TestIdentities.organization(jdbc, "OTH");
        UUID reader = TestIdentities.account(jdbc, "reader", otherOrg);
        TestIdentities.assign(jdbc, reader, TestIdentities.role(jdbc, "RD", "Reader", otherOrg, "SALES.READ"),
                "ORGANIZATION", otherOrg);
        String readerBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, reader);

        for (String path : List.of("/api/v1/deliveries", "/api/v1/sales-invoices", "/api/v1/customer-receipts")) {
            JsonNode foreign = list(path, readerBearer, "organizationId", org.toString());
            JsonNode nonexistent = list(path, bearer, "organizationId", UUID.randomUUID().toString());
            assertThat(foreign.get("items")).as(path).isEmpty();
            assertThat(foreign.toString()).as(path + ": same answer as a company that does not exist")
                    .isEqualTo(nonexistent.toString());
        }
    }

    @Test
    @DisplayName("a page of three costs the same statements as a page of one — names, lines and status are batched")
    void pageCostDoesNotGrowWithRows() throws Exception {
        for (String path : List.of("/api/v1/deliveries", "/api/v1/sales-invoices", "/api/v1/customer-receipts",
                "/api/v1/sales-orders")) {
            long one = StatementCount.of(entityManagerFactory, () -> listQuietly(path, "1")).statements();
            long three = StatementCount.of(entityManagerFactory, () -> listQuietly(path, "3")).statements();
            assertThat(three).as(path + ": statements for 3 rows vs 1").isEqualTo(one);
        }
    }

    @Test
    @DisplayName("sales orders and stock movements name their products — and a page of three still costs what a page of one does (plan 19b)")
    void ordersAndMovementsCarryNames() throws Exception {
        JsonNode order = list("/api/v1/sales-orders", bearer, "organizationId", org.toString(), "limit", "1")
                .get("items").get(0);
        assertThat(order.get("customerName").stringValue()).isEqualTo("Corner Shop");
        assertThat(order.get("locationCode").stringValue()).isEqualTo("HQ");
        assertThat(order.get("lines").get(0).get("productName").stringValue()).isEqualTo("Fresh Milk");
        assertThat(order.get("lines").get(0).get("uomCode").stringValue()).isEqualTo(uomCode);

        JsonNode movement = list("/api/v1/inventory/movements", bearer, "locationId", location.toString(), "limit", "1")
                .get("items").get(0);
        assertThat(movement.get("productCode").stringValue()).isEqualTo(productCode);
        assertThat(movement.get("productName").stringValue()).isEqualTo("Fresh Milk");

        long one = StatementCount.of(entityManagerFactory, () -> movementsQuietly("1")).statements();
        long three = StatementCount.of(entityManagerFactory, () -> movementsQuietly("3")).statements();
        assertThat(three).as("movement statements for 3 rows vs 1").isEqualTo(one);
    }

    private JsonNode movementsQuietly(String limit) {
        try {
            return list("/api/v1/inventory/movements", bearer, "locationId", location.toString(), "limit", limit);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private JsonNode listQuietly(String path, String limit) {
        try {
            return list(path, bearer, "organizationId", org.toString(), "limit", limit);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("a cursor from another list is 400 COMMON.INVALID_CURSOR")
    void foreignCursorIsRefused() throws Exception {
        String deliveriesCursor = list("/api/v1/deliveries", bearer, "organizationId", org.toString(), "limit", "1")
                .get("nextCursor").stringValue();
        MvcResult result = mvc.perform(get("/api/v1/sales-invoices").header(HttpHeaders.AUTHORIZATION, bearer)
                .param("organizationId", org.toString()).param("cursor", deliveriesCursor)).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(json.readTree(result.getResponse().getContentAsString()).get("code").stringValue())
                .isEqualTo("COMMON.INVALID_CURSOR");
    }
}
