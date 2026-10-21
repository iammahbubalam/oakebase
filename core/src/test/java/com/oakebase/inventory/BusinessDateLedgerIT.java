package com.oakebase.inventory;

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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Core plan 27 end to end: a date that becomes a ledger fact is checked where it becomes permanent - the journal and the
 * stock ledger - and a refused date leaves nothing behind. Dates are relative to the real clock, because the rule is.
 * A 31-day back window is switched on here, so one class covers both limits; the default (window off) is the unit test's.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@TestPropertySource(properties = "oakebase.business-date.max-backdate=P31D")
@DisplayName("business dates on the ledger")
class BusinessDateLedgerIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    private UUID org;
    private UUID shop;
    private UUID other;
    private UUID product;
    /** An ordinary account the manual journals in these tests debit - not the control account, which only stock movements move. */
    private UUID debited;
    private UUID equity;
    private String bearer;

    @BeforeEach
    void seed() {
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        org = TestIdentities.organization(jdbc, "BDL");
        TestIdentities.withBooks(jdbc, org);
        TestIdentities.transitLocation(jdbc, org);
        shop = TestIdentities.location(jdbc, org, "SH", null, null, "STORE", "HOLD_STOCK", "SELL", "RECEIVE");
        other = TestIdentities.location(jdbc, org, "OT", null, null, "STORE", "HOLD_STOCK", "SELL", "RECEIVE");
        UUID uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id",
                UUID.class, UniqueCode.of("L"));
        product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, org, UniqueCode.of("MILK"), uom);
        debited = account("INVENTORY_LOSS");
        equity = account("OPENING_BALANCE_EQUITY");
    }

    private UUID account(String role) {
        return jdbc.queryForObject("SELECT id FROM accounting.account WHERE organization_id = ? AND role = ?", UUID.class, org, role);
    }

    private static String ago(int days) {
        return Instant.now().minus(days, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString();
    }

    private static String ahead(int days) {
        return Instant.now().plus(days, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString();
    }

    // ------------------------------------------------------------------ the future

    @Test
    @DisplayName("an adjustment, a transfer and a manual journal dated days ahead are each refused with nothing written")
    void futureRefusedAtBothFunnels() throws Exception {
        assertThat(adjust(shop, "10", "OPENING_BALANCE", ago(1)).getResponse().getStatus()).isEqualTo(201);
        int movementsBefore = movements();
        int entriesBefore = entries();

        MvcResult adjustment = adjust(shop, "5", "RECOUNT", ahead(3));
        assertThat(adjustment.getResponse().getStatus()).isEqualTo(422);
        assertThat(code(adjustment)).isEqualTo("COMMON.DATE_TOO_FAR_AHEAD");

        MvcResult transfer = send("/api/v1/stock-transfers", """
                {"mode":"SEND","fromLocationId":"%s","toLocationId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","quantity":2}]}""".formatted(shop, other, ahead(400), product));
        assertThat(code(transfer)).as("a stock-only leg has no period check; the date rule is its only guard")
                .isEqualTo("COMMON.DATE_TOO_FAR_AHEAD");

        MvcResult journal = send("/api/v1/journal-entries", journalBody("MANUAL", ahead(30)));
        assertThat(code(journal)).isEqualTo("COMMON.DATE_TOO_FAR_AHEAD");

        assertThat(movements()).as("no movement written").isEqualTo(movementsBefore);
        assertThat(entries()).as("no entry written").isEqualTo(entriesBefore);
        assertThat(onHand(shop)).isEqualByComparingTo("10");
    }

    @Test
    @DisplayName("a manual journal reversal dated in the future is refused too")
    void reversalFutureRefused() throws Exception {
        MvcResult posted = send("/api/v1/journal-entries", journalBody("MANUAL", ago(2)));
        assertThat(posted.getResponse().getStatus()).isEqualTo(201);
        String id = json.readTree(posted.getResponse().getContentAsString()).get("id").stringValue();

        MvcResult refused = send("/api/v1/journal-entries/" + id + "/reverse", "{\"occurredAt\":\"" + ahead(5) + "\"}");
        assertThat(code(refused)).isEqualTo("COMMON.DATE_TOO_FAR_AHEAD");
        assertThat(entries()).isEqualTo(1);
    }

    @Test
    @DisplayName("a prepared draft or an order dated ahead is not a ledger fact and is still accepted")
    void futureDraftStillAccepted() throws Exception {
        UUID customer = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop') RETURNING id
                """, UUID.class, org, UniqueCode.of("CUST"));
        UUID uom = jdbc.queryForObject("SELECT base_uom_id FROM catalog.product WHERE id = ?", UUID.class, product);
        MvcResult order = send("/api/v1/sales-orders", """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitPrice":70}]}"""
                .formatted(org, shop, customer, ahead(20), product, uom));
        assertThat(order.getResponse().getStatus()).as(order.getResponse().getContentAsString()).isEqualTo(201);
    }

    // ------------------------------------------------------------------ the optional back window

    @Test
    @DisplayName("with a 31-day window, a fact older than it is refused and one inside it is accepted")
    void backWindow() throws Exception {
        assertThat(adjust(shop, "10", "OPENING_BALANCE", ago(1)).getResponse().getStatus()).isEqualTo(201);

        MvcResult old = adjust(shop, "-1", "WASTAGE", ago(60));
        assertThat(code(old)).isEqualTo("COMMON.DATE_TOO_FAR_BACK");
        assertThat(adjust(shop, "-1", "WASTAGE", ago(20)).getResponse().getStatus()).isEqualTo(201);

        assertThat(code(send("/api/v1/journal-entries", journalBody("MANUAL", ago(90))))).isEqualTo("COMMON.DATE_TOO_FAR_BACK");
        assertThat(send("/api/v1/journal-entries", journalBody("MANUAL", ago(10))).getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    @DisplayName("opening balances describe the past by nature: exempt from the back window - the stock and the books alike")
    void openingBalancesExempt() throws Exception {
        MvcResult opening = adjust(shop, "10", "OPENING_BALANCE", ago(300));
        assertThat(opening.getResponse().getStatus()).as(opening.getResponse().getContentAsString()).isEqualTo(201);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.journal_entry WHERE organization_id = ? "
                + "AND source_doc_type = 'OPENING_STOCK'", Integer.class, org)).isEqualTo(1);

        assertThat(send("/api/v1/journal-entries", journalBody("OPENING_BALANCE", ago(300))).getResponse().getStatus())
                .isEqualTo(201);
        assertThat(code(send("/api/v1/journal-entries", journalBody("OPENING_BALANCE", ahead(30)))))
                .as("never exempt from the future limit").isEqualTo("COMMON.DATE_TOO_FAR_AHEAD");
    }

    @Test
    @DisplayName("a refused request with an Idempotency-Key does not block the corrected retry under the same key")
    void refusedRequestDoesNotPoisonTheKey() throws Exception {
        String key = UUID.randomUUID().toString();
        assertThat(code(adjustWithKey(shop, "10", "OPENING_BALANCE", ahead(9), key))).isEqualTo("COMMON.DATE_TOO_FAR_AHEAD");
        MvcResult corrected = adjustWithKey(shop, "10", "OPENING_BALANCE", ago(1), key);
        assertThat(corrected.getResponse().getStatus()).as(corrected.getResponse().getContentAsString()).isEqualTo(201);
        assertThat(movements()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ helpers

    private MvcResult adjust(UUID place, String quantity, String reason, String occurredAt) throws Exception {
        return adjustWithKey(place, quantity, reason, occurredAt, UUID.randomUUID().toString());
    }

    private MvcResult adjustWithKey(UUID place, String quantity, String reason, String occurredAt, String key) throws Exception {
        return mvc.perform(post("/api/v1/inventory/adjustments").header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content("""
                        {"locationId":"%s","productId":"%s","quantity":%s,"unitCost":10,"reasonCode":"%s","occurredAt":"%s"}"""
                        .formatted(place, product, quantity, reason, occurredAt))).andReturn();
    }

    private MvcResult send(String path, String body) throws Exception {
        return mvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    private String journalBody(String type, String occurredAt) {
        return """
                {"organizationId":"%s","occurredAt":"%s","sourceDocType":"%s",
                 "lines":[{"accountId":"%s","debit":100},{"accountId":"%s","credit":100}]}"""
                .formatted(org, occurredAt, type, debited, equity);
    }

    private int movements() {
        return jdbc.queryForObject("""
                SELECT count(*) FROM inventory.stock_movement m JOIN organization.location l ON l.id = m.location_id
                WHERE l.organization_id = ?""", Integer.class, org);
    }

    private int entries() {
        return jdbc.queryForObject("SELECT count(*) FROM accounting.journal_entry WHERE organization_id = ?", Integer.class, org);
    }

    private java.math.BigDecimal onHand(UUID place) {
        return jdbc.queryForObject("SELECT coalesce(sum(quantity_on_hand), 0) FROM inventory.stock_balance WHERE location_id = ?",
                java.math.BigDecimal.class, place);
    }

    private String code(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString()).path("code").stringValue();
    }
}
