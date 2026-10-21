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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Receipts that settle several invoices, none, or part of one; applying money later; taking a match back; and a customer's open
 * items (core plan 43, X3c) - over HTTP, with real invoices made by the order -> delivery -> invoice chain (each 10 @ 70 = 700).
 * Fixtures other than the chain are raw SQL.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("customer receipts: allocations, advances, unapply, open items")
class CustomerReceiptAllocationApiIT extends AbstractIntegrationTest {

    private static final String RECEIPTS = "/api/v1/customer-receipts";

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
    private UUID baseUom;
    private UUID product;
    private UUID customer;
    private UUID otherCustomer;
    private UUID arAccount;

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("INSERT INTO organization.organization (code, name) VALUES (?, 'Alloc Co') RETURNING id",
                UUID.class, UniqueCode.of("RA"));
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        location = TestIdentities.locationOf(jdbc, "STORE", organization, UniqueCode.of("BR"), "HQ", null, false);
        baseUom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id", UUID.class, UniqueCode.of("L"));
        product = jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Milk', ?) RETURNING id",
                UUID.class, organization, UniqueCode.of("MILK"), baseUom);
        jdbc.update("INSERT INTO inventory.stock_balance (location_id, product_id, quantity_on_hand, avg_unit_cost) VALUES (?, ?, 100000, 50.0000)",
                location, product);
        customer = jdbc.queryForObject("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop A') RETURNING id",
                UUID.class, organization, UniqueCode.of("CUST"));
        otherCustomer = jdbc.queryForObject("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop B') RETURNING id",
                UUID.class, organization, UniqueCode.of("CUSTB"));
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

    private MvcResult send(String as, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, as)).andReturn();
    }

    private MvcResult postJson(String as, String path, String key, String content) throws Exception {
        MockHttpServletRequestBuilder request = post(path).contentType(MediaType.APPLICATION_JSON).content(content);
        if (key != null) {
            request = request.header("Idempotency-Key", key);
        }
        return send(as, request);
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    /** An invoice of 10 @ 70 = 700 for {@code customer}, through the real chain. */
    private UUID invoice() throws Exception {
        JsonNode order = body(postJson(bearer, "/api/v1/sales-orders", key(), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":10,"unitPrice":70.0000}]}
                """.formatted(organization, location, customer, product, baseUom)));
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
        send(bearer, post("/api/v1/sales-orders/" + orderId + "/confirm").header("Idempotency-Key", key()));
        JsonNode delivery = body(postJson(bearer, "/api/v1/deliveries", key(), """
                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z","lines":[{"salesOrderLineId":"%s","quantity":10}]}
                """.formatted(orderId, lineId)));
        MvcResult invoice = postJson(bearer, "/api/v1/sales-invoices", key(), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"2026-09-23T09:00:00Z",
                 "lines":[{"deliveryLineId":"%s","quantity":10,"unitPrice":70.0000}]}
                """.formatted(organization, location, customer,
                delivery.get("lines").get(0).get("id").stringValue()));
        assertThat(invoice.getResponse().getStatus()).isEqualTo(201);
        return UUID.fromString(body(invoice).get("id").stringValue());
    }

    private static String allocation(UUID invoiceId, String amount) {
        return "{\"documentType\":\"SALES_INVOICE\",\"documentId\":\"" + invoiceId + "\",\"amount\":" + amount + "}";
    }

    /** A receipt for {@code customer}; {@code tail} is the part of the JSON that says what it settles (or nothing). */
    private MvcResult receipt(String as, UUID forCustomer, String amount, String tail) throws Exception {
        return postJson(as, RECEIPTS, key(), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","amount":%s,"paymentMethod":"CASH",
                 "occurredAt":"2026-09-25T09:00:00Z"%s}
                """.formatted(organization, location, forCustomer, amount, tail.isEmpty() ? "" : "," + tail));
    }

    private MvcResult receipt(String amount, String tail) throws Exception {
        return receipt(bearer, customer, amount, tail);
    }

    private static String allocations(String... items) {
        return "\"allocations\":[" + String.join(",", items) + "]";
    }

    private JsonNode invoiceView(UUID id) throws Exception {
        return body(send(bearer, get("/api/v1/sales-invoices/" + id)));
    }

    private JsonNode receiptView(UUID id) throws Exception {
        return body(send(bearer, get(RECEIPTS + "/" + id)));
    }

    private MvcResult openItems(String as, UUID forCustomer, String asOf) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/v1/customers/" + forCustomer + "/open-items")
                .param("organizationId", organization.toString());
        if (asOf != null) {
            request = request.param("asOf", asOf);
        }
        return send(as, request);
    }

    private static String code(JsonNode problem) {
        return problem.get("code").stringValue();
    }

    private int countReceipts() {
        return jdbc.queryForObject("SELECT count(*) FROM sales.customer_receipt WHERE organization_id = ?", Integer.class, organization);
    }

    private int countEntries() {
        return jdbc.queryForObject("SELECT count(*) FROM accounting.journal_entry WHERE organization_id = ?", Integer.class, organization);
    }

    // ---------------------------------------------------------------- one receipt, several invoices

    @Test
    @DisplayName("one receipt settles three invoices, two in full and one in part: the receipt lists its matches, the invoices change status, the books stay balanced")
    void oneReceiptSeveralInvoices() throws Exception {
        UUID a = invoice(), b = invoice(), c = invoice();

        MvcResult made = receipt("1500", allocations(allocation(a, "700"), allocation(b, "700"), allocation(c, "100")));

        assertThat(made.getResponse().getStatus()).isEqualTo(201);
        JsonNode receipt = body(made);
        assertThat(receipt.get("allocations")).hasSize(3);
        assertThat(receipt.get("allocations").get(0).get("documentType").stringValue()).isEqualTo("SALES_INVOICE");
        assertThat(receipt.get("allocations").get(0).get("documentId").stringValue()).isEqualTo(a.toString());
        assertThat(receipt.get("allocations").get(0).get("documentNo").stringValue()).isEqualTo(invoiceView(a).get("invoiceNo").stringValue());
        assertThat(receipt.get("allocations").get(2).get("amount").asDecimal()).isEqualByComparingTo("100");
        assertThat(receipt.get("unallocatedAmount").asDecimal()).isEqualByComparingTo("0");
        assertThat(receipt.get("paidDocumentType").isNull()).as("it settled several documents, so there is no single one to name").isTrue();
        assertThat(receipt.get("paidDocumentId").isNull()).isTrue();

        assertThat(invoiceView(a).get("paymentStatus").stringValue()).isEqualTo("PAID");
        assertThat(invoiceView(b).get("paymentStatus").stringValue()).isEqualTo("PAID");
        assertThat(invoiceView(c).get("paymentStatus").stringValue()).isEqualTo("PARTIALLY_PAID");
        assertThat(invoiceView(c).get("amountOutstanding").asDecimal()).isEqualByComparingTo("600");
        assertThat(ledger.accountBalance(arAccount, null)).as("2100 billed, 1500 received").isEqualByComparingTo("600");
        assertThat(ledger.trialBalance(organization, null, null).stream().map(r -> r.net()).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("0");
        assertThat(body(receiptList()).get("items").get(0).get("allocations")).as("the list shows the same matches").hasSize(3);
    }

    private MvcResult receiptList() throws Exception {
        return send(bearer, get(RECEIPTS).param("organizationId", organization.toString()));
    }

    @Test
    @DisplayName("the single-document shorthand still means the whole amount against that document, and the receipt still names it")
    void shorthandStillWorks() throws Exception {
        UUID a = invoice();

        JsonNode receipt = body(receipt("700", "\"paidDocumentType\":\"SALES_INVOICE\",\"paidDocumentId\":\"" + a + "\""));

        assertThat(receipt.get("paidDocumentType").stringValue()).isEqualTo("SALES_INVOICE");
        assertThat(receipt.get("paidDocumentId").stringValue()).isEqualTo(a.toString());
        assertThat(receipt.get("allocations")).hasSize(1);
        assertThat(receipt.get("unallocatedAmount").asDecimal()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("a receipt that settles part of an invoice and keeps the rest as a credit: the remainder is the customer's unapplied money")
    void partlyAllocatedKeepsTheRest() throws Exception {
        UUID a = invoice();

        JsonNode receipt = body(receipt("1000", allocations(allocation(a, "400"))));

        assertThat(receipt.get("unallocatedAmount").asDecimal()).isEqualByComparingTo("600");
        assertThat(receipt.get("paidDocumentId").stringValue()).as("exactly one document was settled").isEqualTo(a.toString());
        assertThat(ledger.accountBalance(arAccount, null)).as("700 billed, 1000 received").isEqualByComparingTo("-300");
    }

    // ---------------------------------------------------------------- advances

    @Test
    @DisplayName("a receipt that names nothing is an advance: all of it a credit on the customer, shown as unapplied money")
    void advance() throws Exception {
        MvcResult made = receipt("500", "");

        assertThat(made.getResponse().getStatus()).isEqualTo(201);
        JsonNode receipt = body(made);
        assertThat(receipt.get("allocations")).isEmpty();
        assertThat(receipt.get("unallocatedAmount").asDecimal()).isEqualByComparingTo("500");
        assertThat(receipt.get("paidDocumentType").isNull()).isTrue();
        assertThat(ledger.accountBalance(arAccount, null)).isEqualByComparingTo("-500");

        JsonNode items = body(openItems(bearer, customer, null));
        assertThat(items.get("items")).hasSize(1);
        assertThat(items.get("items").get(0).get("side").stringValue()).isEqualTo("SETTLEMENT");
        assertThat(items.get("items").get(0).get("documentNo").stringValue()).isEqualTo(receipt.get("receiptNo").stringValue());
        assertThat(items.get("creditsOpen").asDecimal()).isEqualByComparingTo("500");
        assertThat(items.get("billsOpen").asDecimal()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("an advance is applied to an invoice later, in pieces; applying more than is left is refused and changes nothing")
    void applyAnAdvance() throws Exception {
        UUID a = invoice();
        UUID receiptId = UUID.fromString(body(receipt("500", "")).get("id").stringValue());

        MvcResult first = postJson(bearer, RECEIPTS + "/" + receiptId + "/allocations", key(), "{" + allocations(allocation(a, "300")) + "}");

        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(first).get("unallocatedAmount").asDecimal()).isEqualByComparingTo("200");
        assertThat(invoiceView(a).get("amountOutstanding").asDecimal()).isEqualByComparingTo("400");

        MvcResult tooMuch = postJson(bearer, RECEIPTS + "/" + receiptId + "/allocations", key(), "{" + allocations(allocation(a, "201")) + "}");
        assertThat(tooMuch.getResponse().getStatus()).isEqualTo(422);
        assertThat(code(body(tooMuch))).isEqualTo("SALES.RECEIPT_ALLOCATIONS_EXCEED_AMOUNT");
        assertThat(receiptView(receiptId).get("unallocatedAmount").asDecimal()).isEqualByComparingTo("200");

        MvcResult rest = postJson(bearer, RECEIPTS + "/" + receiptId + "/allocations", key(), "{" + allocations(allocation(a, "200")) + "}");
        assertThat(rest.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(rest).get("unallocatedAmount").asDecimal()).isEqualByComparingTo("0");
        assertThat(body(rest).get("allocations")).hasSize(2);
        assertThat(invoiceView(a).get("amountOutstanding").asDecimal()).isEqualByComparingTo("200");
    }

    @Test
    @DisplayName("replaying the same Idempotency-Key applies once")
    void applyIsIdempotent() throws Exception {
        UUID a = invoice();
        UUID receiptId = UUID.fromString(body(receipt("500", "")).get("id").stringValue());
        String key = key();
        String content = "{" + allocations(allocation(a, "300")) + "}";

        MvcResult once = postJson(bearer, RECEIPTS + "/" + receiptId + "/allocations", key, content);
        MvcResult twice = postJson(bearer, RECEIPTS + "/" + receiptId + "/allocations", key, content);

        assertThat(once.getResponse().getStatus()).isEqualTo(201);
        assertThat(twice.getResponse().getStatus()).isEqualTo(201);
        assertThat(receiptView(receiptId).get("allocations")).hasSize(1);
        assertThat(invoiceView(a).get("amountOutstanding").asDecimal()).isEqualByComparingTo("400");
        assertThat(postJson(bearer, RECEIPTS + "/" + receiptId + "/allocations", null, content).getResponse().getStatus())
                .as("a write without the key is refused").isEqualTo(428);
    }

    // ---------------------------------------------------------------- taking a match back

    @Test
    @DisplayName("undoing a match gives the invoice its debt back and the receipt its money; nothing is posted; the second time is a 404")
    void unapply() throws Exception {
        UUID a = invoice(), b = invoice();
        JsonNode receipt = body(receipt("1400", allocations(allocation(a, "700"), allocation(b, "700"))));
        UUID receiptId = UUID.fromString(receipt.get("id").stringValue());
        String match = receipt.get("allocations").get(0).get("id").stringValue();
        int entriesBefore = countEntries();

        String key = key();
        MvcResult undone = postJson(bearer, RECEIPTS + "/" + receiptId + "/allocations/" + match + "/unapply", key, "");

        assertThat(undone.getResponse().getStatus()).isEqualTo(201);
        JsonNode after = body(undone);
        assertThat(after.get("allocations")).hasSize(1);
        assertThat(after.get("allocations").get(0).get("documentId").stringValue()).isEqualTo(b.toString());
        assertThat(after.get("unallocatedAmount").asDecimal()).isEqualByComparingTo("700");
        assertThat(after.get("paidDocumentId").stringValue()).as("one document is left").isEqualTo(b.toString());
        assertThat(invoiceView(a).get("paymentStatus").stringValue()).isEqualTo("UNPAID");
        assertThat(invoiceView(b).get("paymentStatus").stringValue()).isEqualTo("PAID");
        assertThat(countEntries()).as("matching posts nothing").isEqualTo(entriesBefore);

        assertThat(postJson(bearer, RECEIPTS + "/" + receiptId + "/allocations/" + match + "/unapply", key, "").getResponse().getStatus())
                .as("the same key replays the stored answer").isEqualTo(201);
        MvcResult again = postJson(bearer, RECEIPTS + "/" + receiptId + "/allocations/" + match + "/unapply", key(), "");
        assertThat(again.getResponse().getStatus()).isEqualTo(404);
        assertThat(code(body(again))).isEqualTo("SALES.RECEIPT_ALLOCATION_NOT_FOUND");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.allocation WHERE organization_id = ? AND kind = 'UNAPPLY'",
                Integer.class, organization)).isEqualTo(1);

        MvcResult reapply = postJson(bearer, RECEIPTS + "/" + receiptId + "/allocations", key(), "{" + allocations(allocation(a, "700")) + "}");
        assertThat(reapply.getResponse().getStatus()).as("the freed money can be matched again").isEqualTo(201);
        assertThat(invoiceView(a).get("paymentStatus").stringValue()).isEqualTo("PAID");
    }

    @Test
    @DisplayName("a match of another receipt, an unknown id, and a match already undone all answer the same 404 on this receipt")
    void unapplyOnlyThisReceiptsMatches() throws Exception {
        UUID a = invoice(), b = invoice();
        JsonNode mine = body(receipt("700", allocations(allocation(a, "700"))));
        JsonNode theirs = body(receipt("700", allocations(allocation(b, "700"))));
        UUID myReceipt = UUID.fromString(mine.get("id").stringValue());
        String theirMatch = theirs.get("allocations").get(0).get("id").stringValue();

        for (String match : new String[]{theirMatch, UUID.randomUUID().toString()}) {
            MvcResult refused = postJson(bearer, RECEIPTS + "/" + myReceipt + "/allocations/" + match + "/unapply", key(), "");
            assertThat(refused.getResponse().getStatus()).isEqualTo(404);
            assertThat(code(body(refused))).isEqualTo("SALES.RECEIPT_ALLOCATION_NOT_FOUND");
        }
        assertThat(invoiceView(b).get("paymentStatus").stringValue()).as("the other receipt's match is untouched").isEqualTo("PAID");
    }

    // ---------------------------------------------------------------- refusals

    @Test
    @DisplayName("the shorthand and a list together, or half of the shorthand, are refused as ambiguous")
    void ambiguousRequests() throws Exception {
        UUID a = invoice();
        int before = countReceipts();

        MvcResult both = receipt("700", "\"paidDocumentType\":\"SALES_INVOICE\",\"paidDocumentId\":\"" + a + "\"," + allocations(allocation(a, "700")));
        MvcResult half = receipt("700", "\"paidDocumentType\":\"SALES_INVOICE\"");

        for (MvcResult refused : List.of(both, half)) {
            assertThat(refused.getResponse().getStatus()).isEqualTo(400);
            assertThat(code(body(refused))).isEqualTo("SALES.RECEIPT_ALLOCATION_AMBIGUOUS");
        }
        assertThat(countReceipts()).isEqualTo(before);
    }

    @Test
    @DisplayName("allocations that add up to more than the receipt, another customer's invoice, a nonexistent invoice, and more than an invoice owes each refuse the whole receipt and write nothing")
    void refusalsWriteNothing() throws Exception {
        UUID a = invoice();
        int receipts = countReceipts(), entries = countEntries();

        MvcResult tooMuch = receipt("600", allocations(allocation(a, "400"), allocation(a, "300")));
        assertThat(tooMuch.getResponse().getStatus()).isEqualTo(422);
        assertThat(code(body(tooMuch))).isEqualTo("SALES.RECEIPT_ALLOCATIONS_EXCEED_AMOUNT");

        MvcResult foreign = receipt(bearer, otherCustomer, "700", allocations(allocation(a, "700")));
        MvcResult fake = receipt(bearer, otherCustomer, "700", allocations(allocation(UUID.randomUUID(), "700")));
        for (MvcResult refused : List.of(foreign, fake)) {
            assertThat(refused.getResponse().getStatus()).isEqualTo(404);
            assertThat(code(body(refused))).as("someone else's invoice looks exactly like none (rule 16)").isEqualTo("SALES.PAID_DOCUMENT_NOT_FOUND");
        }

        MvcResult oneRefusedAmongMany = receipt("2000", allocations(allocation(a, "400"), allocation(a, "400")));
        assertThat(oneRefusedAmongMany.getResponse().getStatus()).as("400 + 400 is more than the 700 it owes").isEqualTo(409);
        assertThat(code(body(oneRefusedAmongMany))).isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE");

        assertThat(countReceipts()).as("not even the receipt itself was kept").isEqualTo(receipts);
        assertThat(countEntries()).isEqualTo(entries);
        assertThat(invoiceView(a).get("paymentStatus").stringValue()).isEqualTo("UNPAID");
    }

    // ---------------------------------------------------------------- who may

    @Test
    @DisplayName("applying and undoing need SALES.RECEIVE at the receipt's place: reading is not enough (403), and a stranger gets the 404 of a receipt that does not exist")
    void permissionsAndScope() throws Exception {
        UUID a = invoice();
        JsonNode receipt = body(receipt("700", allocations(allocation(a, "300"))));
        UUID receiptId = UUID.fromString(receipt.get("id").stringValue());
        String match = receipt.get("allocations").get(0).get("id").stringValue();

        String reader = bearerAt(location, "SALES.READ");
        String receiver = bearerAt(location, "SALES.READ", "SALES.RECEIVE");
        String stranger = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.account(jdbc, "nobody", organization));

        assertThat(postJson(reader, RECEIPTS + "/" + receiptId + "/allocations", key(), "{" + allocations(allocation(a, "100")) + "}")
                .getResponse().getStatus()).isEqualTo(403);
        assertThat(postJson(reader, RECEIPTS + "/" + receiptId + "/allocations/" + match + "/unapply", key(), "")
                .getResponse().getStatus()).isEqualTo(403);
        for (MvcResult refused : List.of(
                postJson(stranger, RECEIPTS + "/" + receiptId + "/allocations", key(), "{" + allocations(allocation(a, "100")) + "}"),
                postJson(stranger, RECEIPTS + "/" + UUID.randomUUID() + "/allocations", key(), "{" + allocations(allocation(a, "100")) + "}"),
                postJson(stranger, RECEIPTS + "/" + receiptId + "/allocations/" + match + "/unapply", key(), ""))) {
            assertThat(refused.getResponse().getStatus()).isEqualTo(404);
            assertThat(code(body(refused))).isEqualTo("SALES.CUSTOMER_RECEIPT_NOT_FOUND");
        }
        assertThat(receiptView(receiptId).get("allocations")).as("nothing the refused callers tried took effect").hasSize(1);

        assertThat(postJson(receiver, RECEIPTS + "/" + receiptId + "/allocations", key(), "{" + allocations(allocation(a, "100")) + "}")
                .getResponse().getStatus()).isEqualTo(201);
    }

    private String bearerAt(UUID place, String... permissions) {
        UUID account = TestIdentities.account(jdbc, "alloc", organization);
        TestIdentities.assign(jdbc, account, TestIdentities.role(jdbc, "RR", "Receipt role", organization, permissions), "LOCATION", place);
        return "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    // ---------------------------------------------------------------- open items

    @Test
    @DisplayName("a customer's open items: what is still owed with the invoice numbers, the money not yet applied, as of a day; refused without SALES.READ, and another organization's customer is a 404")
    void openItemsOfACustomer() throws Exception {
        UUID a = invoice(), b = invoice();
        JsonNode paid = body(receipt("1000", allocations(allocation(a, "700"), allocation(b, "100"))));
        receipt("250", "");

        JsonNode now = body(openItems(bearer, customer, null));
        assertThat(now.get("items")).extracting(item -> item.get("side").stringValue())
                .as("the second invoice, the part of the first receipt not applied, and the advance")
                .containsExactly("BILL", "SETTLEMENT", "SETTLEMENT");
        assertThat(now.get("items").get(0).get("documentId").stringValue()).isEqualTo(b.toString());
        assertThat(now.get("items").get(0).get("documentNo").stringValue()).isEqualTo(invoiceView(b).get("invoiceNo").stringValue());
        assertThat(now.get("items").get(0).get("amount").asDecimal()).isEqualByComparingTo("700");
        assertThat(now.get("items").get(0).get("open").asDecimal()).isEqualByComparingTo("600");
        assertThat(now.get("items").get(1).get("documentNo").stringValue()).isEqualTo(paid.get("receiptNo").stringValue());
        assertThat(now.get("items").get(1).get("open").asDecimal()).isEqualByComparingTo("200");
        assertThat(now.get("items").get(2).get("open").asDecimal()).isEqualByComparingTo("250");
        assertThat(now.get("billsOpen").asDecimal()).isEqualByComparingTo("600");
        assertThat(now.get("creditsOpen").asDecimal()).isEqualByComparingTo("450");
        assertThat(paid.get("unallocatedAmount").asDecimal()).isEqualByComparingTo("200");

        assertThat(body(openItems(bearer, customer, "2026-09-22")).get("items")).as("before the invoices existed").isEmpty();
        JsonNode day = body(openItems(bearer, customer, "2026-09-24"));
        assertThat(day.get("billsOpen").asDecimal()).as("invoiced, not yet paid").isEqualByComparingTo("1400");
        assertThat(day.get("creditsOpen").asDecimal()).isEqualByComparingTo("0");
        assertThat(body(openItems(bearer, otherCustomer, null)).get("items")).isEmpty();

        String noRead = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.account(jdbc, "nobody", organization));
        assertThat(openItems(noRead, customer, null).getResponse().getStatus()).isEqualTo(403);
        MvcResult missing = openItems(bearer, UUID.randomUUID(), null);
        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
        assertThat(code(body(missing))).isEqualTo("SALES.CUSTOMER_NOT_FOUND");
    }

    @Test
    @DisplayName("a receipt cannot be matched to a free (zero-total) invoice")
    void freeInvoiceIsNotPayable() throws Exception {
        // a zero-priced sale: the chain with unitPrice 0 posts no receivable
        JsonNode order = body(postJson(bearer, "/api/v1/sales-orders", key(), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitPrice":0}]}
                """.formatted(organization, location, customer, product, baseUom)));
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        send(bearer, post("/api/v1/sales-orders/" + orderId + "/confirm").header("Idempotency-Key", key()));
        JsonNode delivery = body(postJson(bearer, "/api/v1/deliveries", key(), """
                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z","lines":[{"salesOrderLineId":"%s","quantity":1}]}
                """.formatted(orderId, order.get("lines").get(0).get("id").stringValue())));
        JsonNode free = body(postJson(bearer, "/api/v1/sales-invoices", key(), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"2026-09-23T09:00:00Z",
                 "lines":[{"deliveryLineId":"%s","quantity":1,"unitPrice":0}]}
                """.formatted(organization, location, customer, delivery.get("lines").get(0).get("id").stringValue())));
        UUID freeId = UUID.fromString(free.get("id").stringValue());

        MvcResult refused = receipt("10", allocations(allocation(freeId, "10")));

        assertThat(refused.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(body(refused))).isEqualTo("SALES.PAID_DOCUMENT_NOT_PAYABLE");
    }
}
