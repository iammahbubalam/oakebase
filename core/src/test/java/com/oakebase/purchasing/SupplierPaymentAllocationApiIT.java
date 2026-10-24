package com.oakebase.purchasing;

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
 * Payments that settle several bills, none, or part of one; applying money later; taking a match back; and a supplier's open
 * items (core plan 43, X3d) - over HTTP, with real direct purchases as the bills (each 10 @ 50 = 500). Fixtures other than the
 * purchases are raw SQL.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("supplier payments: allocations, advances, unapply, open items")
class SupplierPaymentAllocationApiIT extends AbstractIntegrationTest {

    private static final String PAYMENTS = "/api/v1/supplier-payments";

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
    private UUID stockLocation;
    private UUID baseUom;
    private UUID product;
    private UUID supplier;
    private UUID otherSupplier;
    private UUID apAccount;

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("INSERT INTO organization.organization (code, name) VALUES (?, 'Pay Co') RETURNING id",
                UUID.class, UniqueCode.of("SP"));
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        stockLocation = TestIdentities.locationOf(jdbc, "WAREHOUSE", organization, UniqueCode.of("WH"), "Main", null, false);
        baseUom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Piece') RETURNING id", UUID.class, UniqueCode.of("PC"));
        product = jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Ghee', ?) RETURNING id",
                UUID.class, organization, UniqueCode.of("GHE"), baseUom);
        supplier = jdbc.queryForObject("INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, 'Dairy A') RETURNING id",
                UUID.class, organization, UniqueCode.of("SUP"));
        otherSupplier = jdbc.queryForObject("INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, 'Dairy B') RETURNING id",
                UUID.class, organization, UniqueCode.of("SUPB"));
        account("1300", "Inventory", "ASSET", "DEBIT", "INVENTORY");
        account("2050", "GRNI", "LIABILITY", "CREDIT", "GRNI");
        apAccount = account("2000", "Accounts Payable", "LIABILITY", "CREDIT", "AP_CONTROL");
        account("1000", "Bank", "ASSET", "DEBIT", "BANK");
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

    /** A direct purchase of 10 @ 50 = 500 from {@code from}: a bill. */
    private UUID bill(UUID from) throws Exception {
        MvcResult made = postJson(bearer, "/api/v1/direct-purchases", key(), """
                {"organizationId":"%s","locationId":"%s","supplierId":"%s","occurredAt":"2026-09-20T10:00:00Z","memo":"t",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":10,"unitCost":50.0000}]}
                """.formatted(organization, stockLocation, from, product, baseUom));
        assertThat(made.getResponse().getStatus()).isEqualTo(201);
        return UUID.fromString(body(made).get("id").stringValue());
    }

    private UUID bill() throws Exception {
        return bill(supplier);
    }

    private static String allocation(UUID billId, String amount) {
        return "{\"documentType\":\"DIRECT_PURCHASE\",\"documentId\":\"" + billId + "\",\"amount\":" + amount + "}";
    }

    private static String allocations(String... items) {
        return "\"allocations\":[" + String.join(",", items) + "]";
    }

    private MvcResult payment(String as, UUID toSupplier, String amount, String tail) throws Exception {
        return postJson(as, PAYMENTS, key(), """
                {"organizationId":"%s","supplierId":"%s","amount":%s,"paymentMethod":"CASH","occurredAt":"2026-09-25T09:00:00Z"%s}
                """.formatted(organization, toSupplier, amount, tail.isEmpty() ? "" : "," + tail));
    }

    private MvcResult payment(String amount, String tail) throws Exception {
        return payment(bearer, supplier, amount, tail);
    }

    private JsonNode purchaseView(UUID id) throws Exception {
        return body(send(bearer, get("/api/v1/direct-purchases/" + id)));
    }

    private JsonNode paymentView(UUID id) throws Exception {
        return body(send(bearer, get(PAYMENTS + "/" + id)));
    }

    private MvcResult openItems(String as, UUID forSupplier, String asOf) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/v1/suppliers/" + forSupplier + "/open-items")
                .param("organizationId", organization.toString());
        if (asOf != null) {
            request = request.param("asOf", asOf);
        }
        return send(as, request);
    }

    private static String code(JsonNode problem) {
        return problem.get("code").stringValue();
    }

    private int countPayments() {
        return jdbc.queryForObject("SELECT count(*) FROM purchasing.supplier_payment WHERE organization_id = ?", Integer.class, organization);
    }

    private int countEntries() {
        return jdbc.queryForObject("SELECT count(*) FROM accounting.journal_entry WHERE organization_id = ?", Integer.class, organization);
    }

    private String bearerWith(String... permissions) {
        UUID account = TestIdentities.account(jdbc, "pay", organization);
        TestIdentities.assign(jdbc, account, TestIdentities.role(jdbc, "PR", "Payment role", organization, permissions),
                "ORGANIZATION", organization);
        return "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    // ---------------------------------------------------------------- one payment, several bills

    @Test
    @DisplayName("one payment settles three bills, two in full and one in part: the payment lists its matches, the bills change status, the books stay balanced")
    void onePaymentSeveralBills() throws Exception {
        UUID a = bill(), b = bill(), c = bill();

        MvcResult made = payment("1200", allocations(allocation(a, "500"), allocation(b, "500"), allocation(c, "200")));

        assertThat(made.getResponse().getStatus()).isEqualTo(201);
        JsonNode payment = body(made);
        assertThat(payment.get("allocations")).hasSize(3);
        assertThat(payment.get("allocations").get(0).get("documentType").stringValue()).isEqualTo("DIRECT_PURCHASE");
        assertThat(payment.get("allocations").get(0).get("documentId").stringValue()).isEqualTo(a.toString());
        assertThat(payment.get("allocations").get(0).get("documentNo").stringValue()).isEqualTo(purchaseView(a).get("referenceNo").stringValue());
        assertThat(payment.get("allocations").get(2).get("amount").asDecimal()).isEqualByComparingTo("200");
        assertThat(payment.get("unallocatedAmount").asDecimal()).isEqualByComparingTo("0");
        assertThat(payment.get("paidDocumentType").isNull()).as("it settled several documents, so there is no single one to name").isTrue();
        assertThat(payment.get("paidDocumentId").isNull()).isTrue();

        assertThat(purchaseView(a).get("paymentStatus").stringValue()).isEqualTo("PAID");
        assertThat(purchaseView(b).get("paymentStatus").stringValue()).isEqualTo("PAID");
        assertThat(purchaseView(c).get("paymentStatus").stringValue()).isEqualTo("PARTIALLY_PAID");
        assertThat(purchaseView(c).get("amountOutstanding").asDecimal()).isEqualByComparingTo("300");
        assertThat(ledger.accountBalance(apAccount, null)).as("1500 owed, 1200 paid: a credit of 300").isEqualByComparingTo("-300");
        assertThat(ledger.trialBalance(organization, null, null).stream().map(r -> r.net()).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("0");
        assertThat(body(send(bearer, get(PAYMENTS).param("organizationId", organization.toString()))).get("items").get(0).get("allocations"))
                .as("the list shows the same matches").hasSize(3);
    }

    @Test
    @DisplayName("the single-document shorthand still means the whole amount against that document, and the payment still names it")
    void shorthandStillWorks() throws Exception {
        UUID a = bill();

        JsonNode payment = body(payment("500", "\"paidDocumentType\":\"DIRECT_PURCHASE\",\"paidDocumentId\":\"" + a + "\""));

        assertThat(payment.get("paidDocumentType").stringValue()).isEqualTo("DIRECT_PURCHASE");
        assertThat(payment.get("paidDocumentId").stringValue()).isEqualTo(a.toString());
        assertThat(payment.get("allocations")).hasSize(1);
        assertThat(payment.get("unallocatedAmount").asDecimal()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("a payment that settles part of a bill and keeps the rest as a debit: the remainder is the supplier's unapplied money")
    void partlyAllocatedKeepsTheRest() throws Exception {
        UUID a = bill();

        JsonNode payment = body(payment("800", allocations(allocation(a, "300"))));

        assertThat(payment.get("unallocatedAmount").asDecimal()).isEqualByComparingTo("500");
        assertThat(payment.get("paidDocumentId").stringValue()).as("exactly one document was settled").isEqualTo(a.toString());
        assertThat(ledger.accountBalance(apAccount, null)).as("500 owed, 800 paid: a debit of 300").isEqualByComparingTo("300");
    }

    // ---------------------------------------------------------------- advances

    @Test
    @DisplayName("a payment that names nothing is an advance to the supplier: all of it a debit, shown as unapplied money")
    void advance() throws Exception {
        MvcResult made = payment("500", "");

        assertThat(made.getResponse().getStatus()).isEqualTo(201);
        JsonNode payment = body(made);
        assertThat(payment.get("allocations")).isEmpty();
        assertThat(payment.get("unallocatedAmount").asDecimal()).isEqualByComparingTo("500");
        assertThat(payment.get("paidDocumentType").isNull()).isTrue();
        assertThat(ledger.accountBalance(apAccount, null)).isEqualByComparingTo("500");

        JsonNode items = body(openItems(bearer, supplier, null));
        assertThat(items.get("items")).hasSize(1);
        assertThat(items.get("items").get(0).get("side").stringValue()).isEqualTo("SETTLEMENT");
        assertThat(items.get("items").get(0).get("documentNo").stringValue()).isEqualTo(payment.get("paymentNo").stringValue());
        assertThat(items.get("creditsOpen").asDecimal()).isEqualByComparingTo("500");
        assertThat(items.get("billsOpen").asDecimal()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("an advance is applied to a bill later, in pieces; applying more than is left is refused and changes nothing")
    void applyAnAdvance() throws Exception {
        UUID a = bill();
        UUID paymentId = UUID.fromString(body(payment("400", "")).get("id").stringValue());

        MvcResult first = postJson(bearer, PAYMENTS + "/" + paymentId + "/allocations", key(), "{" + allocations(allocation(a, "300")) + "}");

        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(first).get("unallocatedAmount").asDecimal()).isEqualByComparingTo("100");
        assertThat(purchaseView(a).get("amountOutstanding").asDecimal()).isEqualByComparingTo("200");

        MvcResult tooMuch = postJson(bearer, PAYMENTS + "/" + paymentId + "/allocations", key(), "{" + allocations(allocation(a, "101")) + "}");
        assertThat(tooMuch.getResponse().getStatus()).isEqualTo(422);
        assertThat(code(body(tooMuch))).isEqualTo("PURCHASING.PAYMENT_ALLOCATIONS_EXCEED_AMOUNT");
        assertThat(paymentView(paymentId).get("unallocatedAmount").asDecimal()).isEqualByComparingTo("100");

        MvcResult rest = postJson(bearer, PAYMENTS + "/" + paymentId + "/allocations", key(), "{" + allocations(allocation(a, "100")) + "}");
        assertThat(rest.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(rest).get("unallocatedAmount").asDecimal()).isEqualByComparingTo("0");
        assertThat(body(rest).get("allocations")).hasSize(2);
        assertThat(purchaseView(a).get("amountOutstanding").asDecimal()).isEqualByComparingTo("100");
    }

    @Test
    @DisplayName("replaying the same Idempotency-Key applies once; a write without the key is refused")
    void applyIsIdempotent() throws Exception {
        UUID a = bill();
        UUID paymentId = UUID.fromString(body(payment("400", "")).get("id").stringValue());
        String key = key();
        String content = "{" + allocations(allocation(a, "300")) + "}";

        MvcResult once = postJson(bearer, PAYMENTS + "/" + paymentId + "/allocations", key, content);
        MvcResult twice = postJson(bearer, PAYMENTS + "/" + paymentId + "/allocations", key, content);

        assertThat(once.getResponse().getStatus()).isEqualTo(201);
        assertThat(twice.getResponse().getStatus()).isEqualTo(201);
        assertThat(paymentView(paymentId).get("allocations")).hasSize(1);
        assertThat(purchaseView(a).get("amountOutstanding").asDecimal()).isEqualByComparingTo("200");
        assertThat(postJson(bearer, PAYMENTS + "/" + paymentId + "/allocations", null, content).getResponse().getStatus()).isEqualTo(428);
    }

    // ---------------------------------------------------------------- taking a match back

    @Test
    @DisplayName("undoing a match owes the bill again and gives the payment its money back; nothing is posted; the second time is a 404")
    void unapply() throws Exception {
        UUID a = bill(), b = bill();
        JsonNode payment = body(payment("1000", allocations(allocation(a, "500"), allocation(b, "500"))));
        UUID paymentId = UUID.fromString(payment.get("id").stringValue());
        String match = payment.get("allocations").get(0).get("id").stringValue();
        int entriesBefore = countEntries();

        String key = key();
        MvcResult undone = postJson(bearer, PAYMENTS + "/" + paymentId + "/allocations/" + match + "/unapply", key, "");

        assertThat(undone.getResponse().getStatus()).isEqualTo(201);
        JsonNode after = body(undone);
        assertThat(after.get("allocations")).hasSize(1);
        assertThat(after.get("allocations").get(0).get("documentId").stringValue()).isEqualTo(b.toString());
        assertThat(after.get("unallocatedAmount").asDecimal()).isEqualByComparingTo("500");
        assertThat(after.get("paidDocumentId").stringValue()).as("one document is left").isEqualTo(b.toString());
        assertThat(purchaseView(a).get("paymentStatus").stringValue()).isEqualTo("UNPAID");
        assertThat(purchaseView(b).get("paymentStatus").stringValue()).isEqualTo("PAID");
        assertThat(countEntries()).as("matching posts nothing").isEqualTo(entriesBefore);

        assertThat(postJson(bearer, PAYMENTS + "/" + paymentId + "/allocations/" + match + "/unapply", key, "").getResponse().getStatus())
                .as("the same key replays the stored answer").isEqualTo(201);
        MvcResult again = postJson(bearer, PAYMENTS + "/" + paymentId + "/allocations/" + match + "/unapply", key(), "");
        assertThat(again.getResponse().getStatus()).isEqualTo(404);
        assertThat(code(body(again))).isEqualTo("PURCHASING.PAYMENT_ALLOCATION_NOT_FOUND");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.allocation WHERE organization_id = ? AND kind = 'UNAPPLY'",
                Integer.class, organization)).isEqualTo(1);

        MvcResult reapply = postJson(bearer, PAYMENTS + "/" + paymentId + "/allocations", key(), "{" + allocations(allocation(a, "500")) + "}");
        assertThat(reapply.getResponse().getStatus()).as("the freed money can be matched again").isEqualTo(201);
        assertThat(purchaseView(a).get("paymentStatus").stringValue()).isEqualTo("PAID");
    }

    @Test
    @DisplayName("a match of another payment and an unknown id answer the same 404 on this payment")
    void unapplyOnlyThisPaymentsMatches() throws Exception {
        UUID a = bill(), b = bill();
        JsonNode mine = body(payment("500", allocations(allocation(a, "500"))));
        JsonNode theirs = body(payment("500", allocations(allocation(b, "500"))));
        UUID myPayment = UUID.fromString(mine.get("id").stringValue());
        String theirMatch = theirs.get("allocations").get(0).get("id").stringValue();

        for (String match : new String[]{theirMatch, UUID.randomUUID().toString()}) {
            MvcResult refused = postJson(bearer, PAYMENTS + "/" + myPayment + "/allocations/" + match + "/unapply", key(), "");
            assertThat(refused.getResponse().getStatus()).isEqualTo(404);
            assertThat(code(body(refused))).isEqualTo("PURCHASING.PAYMENT_ALLOCATION_NOT_FOUND");
        }
        assertThat(purchaseView(b).get("paymentStatus").stringValue()).as("the other payment's match is untouched").isEqualTo("PAID");
    }

    // ---------------------------------------------------------------- refusals

    @Test
    @DisplayName("the shorthand and a list together, or half of the shorthand, are refused as ambiguous")
    void ambiguousRequests() throws Exception {
        UUID a = bill();
        int before = countPayments();

        MvcResult both = payment("500", "\"paidDocumentType\":\"DIRECT_PURCHASE\",\"paidDocumentId\":\"" + a + "\"," + allocations(allocation(a, "500")));
        MvcResult half = payment("500", "\"paidDocumentType\":\"DIRECT_PURCHASE\"");

        for (MvcResult refused : List.of(both, half)) {
            assertThat(refused.getResponse().getStatus()).isEqualTo(400);
            assertThat(code(body(refused))).isEqualTo("PURCHASING.PAYMENT_ALLOCATION_AMBIGUOUS");
        }
        assertThat(countPayments()).isEqualTo(before);
    }

    @Test
    @DisplayName("allocations over the payment, another supplier's bill, a nonexistent bill, and more than a bill owes each refuse the whole payment and write nothing")
    void refusalsWriteNothing() throws Exception {
        UUID a = bill();
        int payments = countPayments(), entries = countEntries();

        MvcResult tooMuch = payment("600", allocations(allocation(a, "400"), allocation(a, "300")));
        assertThat(tooMuch.getResponse().getStatus()).isEqualTo(422);
        assertThat(code(body(tooMuch))).isEqualTo("PURCHASING.PAYMENT_ALLOCATIONS_EXCEED_AMOUNT");

        MvcResult foreign = payment(bearer, otherSupplier, "500", allocations(allocation(a, "500")));
        MvcResult fake = payment(bearer, otherSupplier, "500", allocations(allocation(UUID.randomUUID(), "500")));
        for (MvcResult refused : List.of(foreign, fake)) {
            assertThat(refused.getResponse().getStatus()).isEqualTo(404);
            assertThat(code(body(refused))).as("someone else's bill looks exactly like none (rule 16)").isEqualTo("PURCHASING.PAID_DOCUMENT_NOT_FOUND");
        }

        MvcResult overBill = payment("2000", allocations(allocation(a, "300"), allocation(a, "300")));
        assertThat(overBill.getResponse().getStatus()).as("300 + 300 is more than the 500 owed").isEqualTo(409);
        assertThat(code(body(overBill))).isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE");

        assertThat(countPayments()).as("not even the payment itself was kept").isEqualTo(payments);
        assertThat(countEntries()).isEqualTo(entries);
        assertThat(purchaseView(a).get("paymentStatus").stringValue()).isEqualTo("UNPAID");
    }

    // ---------------------------------------------------------------- who may

    @Test
    @DisplayName("applying and undoing need PURCHASING.PAY: reading is not enough (403), and a stranger gets the 404 of a payment that does not exist")
    void permissions() throws Exception {
        UUID a = bill();
        JsonNode payment = body(payment("500", allocations(allocation(a, "300"))));
        UUID paymentId = UUID.fromString(payment.get("id").stringValue());
        String match = payment.get("allocations").get(0).get("id").stringValue();

        String reader = bearerWith("PURCHASING.READ");
        String payer = bearerWith("PURCHASING.READ", "PURCHASING.PAY");
        String stranger = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.account(jdbc, "nobody", organization));
        String body = "{" + allocations(allocation(a, "100")) + "}";

        assertThat(postJson(reader, PAYMENTS + "/" + paymentId + "/allocations", key(), body).getResponse().getStatus()).isEqualTo(403);
        assertThat(postJson(reader, PAYMENTS + "/" + paymentId + "/allocations/" + match + "/unapply", key(), "").getResponse().getStatus()).isEqualTo(403);
        for (MvcResult refused : List.of(
                postJson(stranger, PAYMENTS + "/" + paymentId + "/allocations", key(), body),
                postJson(stranger, PAYMENTS + "/" + UUID.randomUUID() + "/allocations", key(), body),
                postJson(stranger, PAYMENTS + "/" + paymentId + "/allocations/" + match + "/unapply", key(), ""))) {
            assertThat(refused.getResponse().getStatus()).isEqualTo(404);
            assertThat(code(body(refused))).isEqualTo("PURCHASING.SUPPLIER_PAYMENT_NOT_FOUND");
        }
        assertThat(paymentView(paymentId).get("allocations")).as("nothing the refused callers tried took effect").hasSize(1);
        assertThat(postJson(payer, PAYMENTS + "/" + paymentId + "/allocations", key(), body).getResponse().getStatus()).isEqualTo(201);
    }

    // ---------------------------------------------------------------- open items

    @Test
    @DisplayName("a supplier's open items: what is still owed with the bill numbers, the money not yet applied, as of a day; refused without PURCHASING.READ")
    void openItemsOfASupplier() throws Exception {
        UUID a = bill(), b = bill();
        JsonNode paid = body(payment("800", allocations(allocation(a, "500"), allocation(b, "100"))));
        payment("250", "");

        JsonNode now = body(openItems(bearer, supplier, null));
        assertThat(now.get("items")).extracting(item -> item.get("side").stringValue())
                .as("the second bill, the part of the first payment not applied, and the advance")
                .containsExactly("BILL", "SETTLEMENT", "SETTLEMENT");
        assertThat(now.get("items").get(0).get("documentId").stringValue()).isEqualTo(b.toString());
        assertThat(now.get("items").get(0).get("documentNo").stringValue()).isEqualTo(purchaseView(b).get("referenceNo").stringValue());
        assertThat(now.get("items").get(0).get("amount").asDecimal()).isEqualByComparingTo("500");
        assertThat(now.get("items").get(0).get("open").asDecimal()).isEqualByComparingTo("400");
        assertThat(now.get("items").get(1).get("documentNo").stringValue()).isEqualTo(paid.get("paymentNo").stringValue());
        assertThat(now.get("items").get(1).get("open").asDecimal()).isEqualByComparingTo("200");
        assertThat(now.get("items").get(2).get("open").asDecimal()).isEqualByComparingTo("250");
        assertThat(now.get("billsOpen").asDecimal()).isEqualByComparingTo("400");
        assertThat(now.get("creditsOpen").asDecimal()).isEqualByComparingTo("450");

        assertThat(body(openItems(bearer, supplier, "2026-09-19")).get("items")).as("before the bills existed").isEmpty();
        JsonNode day = body(openItems(bearer, supplier, "2026-09-21"));
        assertThat(day.get("billsOpen").asDecimal()).as("billed, not yet paid").isEqualByComparingTo("1000");
        assertThat(day.get("creditsOpen").asDecimal()).isEqualByComparingTo("0");
        assertThat(body(openItems(bearer, otherSupplier, null)).get("items")).isEmpty();

        String noRead = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.account(jdbc, "nobody", organization));
        assertThat(openItems(noRead, supplier, null).getResponse().getStatus()).isEqualTo(403);
        MvcResult unknown = openItems(bearer, UUID.randomUUID(), null);
        assertThat(unknown.getResponse().getStatus()).as("as the statement answers for a supplier that is not here").isEqualTo(409);
        assertThat(code(body(unknown))).isEqualTo("PURCHASING.SUPPLIER_INACTIVE");
    }
}
