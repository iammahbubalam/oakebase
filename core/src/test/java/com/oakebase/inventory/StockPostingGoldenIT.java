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
 * The golden journal of the stock postings (core plan 43, X1c): one scenario through every adjustment reason and a mixed
 * stock count, with the whole journal read back from raw SQL as text and compared verbatim. It was recorded from the code
 * as it stood <em>before</em> stock postings were moved onto account determination, and it must stay green unchanged:
 * an organization with no posting rule gets exactly the journals it always got - same accounts, amounts, sides, tags,
 * descriptions, grouping and order.
 *
 * <p>If this test ever needs its expectation edited, the books changed - say so in the commit, not just here.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("stock postings: the golden journal")
class StockPostingGoldenIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    private UUID org;
    private UUID unit;
    private UUID shop;
    private UUID milk;
    private UUID ghee;
    private String bearer;

    @BeforeEach
    void seed() {
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        org = TestIdentities.organization(jdbc, "GLD");
        TestIdentities.withBooks(jdbc, org);
        TestIdentities.transitLocation(jdbc, org);
        unit = TestIdentities.orgUnit(jdbc, org, "U", null);
        shop = TestIdentities.location(jdbc, org, "SH", null, unit, "STORE", "HOLD_STOCK", "SELL", "RECEIVE");
        UUID litre = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id", UUID.class, UniqueCode.of("L"));
        milk = product("MILK", litre);
        ghee = product("GHEE", litre);
    }

    private UUID product(String code, UUID uom) {
        return jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, ?, ?) RETURNING id",
                UUID.class, org, UniqueCode.of(code), code, uom);
    }

    @Test
    @DisplayName("every adjustment reason, in order, posts exactly this journal")
    void everyAdjustmentReason() throws Exception {
        adjust(milk, "100", "20", "OPENING_BALANCE");
        adjust(milk, "5", "30", "RECOUNT");
        adjust(milk, "2", "40", "CUSTOMER_RETURN");
        adjust(milk, "1", "10", "OTHER");
        adjust(milk, "-4", "0", "WASTAGE");
        adjust(milk, "-3", "0", "DAMAGE");
        adjust(milk, "-2", "0", "PROCESS_LOSS");
        adjust(milk, "-5", "0", "EXPIRY");
        adjust(milk, "-1", "0", "THEFT");
        adjust(milk, "-2", "0", "RECOUNT");
        adjust(milk, "-1", "0", "OTHER");

        assertThat(journal()).containsExactlyElementsOf(EVERY_REASON);
    }

    @Test
    @DisplayName("a count with a gain and a loss posts one entry, the equal recipes summed, in this order")
    void mixedCount() throws Exception {
        adjust(milk, "10", "20", "OPENING_BALANCE");
        adjust(ghee, "4", "300", "OPENING_BALANCE");
        String count = json.readTree(send("/api/v1/stock-counts", """
                {"locationId":"%s","countedAt":"%s","prefill":"NONE","lines":[
                 {"productId":"%s","countedQuantity":8},{"productId":"%s","countedQuantity":6}]}"""
                .formatted(shop, Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS), milk, ghee))).get("id").stringValue();
        send("/api/v1/stock-counts/" + count + "/post", null);

        assertThat(journal()).containsExactlyElementsOf(MIXED_COUNT);
    }

    // ------------------------------------------------------------------ the recorded journals

    private static final List<String> EVERY_REASON = List.of(
            "OPENING_STOCK | Stock adjustment | INVENTORY D2000.0000 C0.0000 | shop=true unit=true | Stock adjustment",
            "OPENING_STOCK | Stock adjustment | OPENING_BALANCE_EQUITY D0.0000 C2000.0000 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY D150.0000 C0.0000 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY_GAIN D0.0000 C150.0000 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY D80.0000 C0.0000 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY_GAIN D0.0000 C80.0000 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY D10.0000 C0.0000 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY_GAIN D0.0000 C10.0000 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY_LOSS D82.9628 C0.0000 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY D0.0000 C82.9628 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY_LOSS D62.2221 C0.0000 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY D0.0000 C62.2221 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY_LOSS D41.4814 C0.0000 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY D0.0000 C41.4814 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY_LOSS D103.7035 C0.0000 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY D0.0000 C103.7035 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY_LOSS D20.7407 C0.0000 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY D0.0000 C20.7407 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY_LOSS D41.4814 C0.0000 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY D0.0000 C41.4814 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY_LOSS D20.7407 C0.0000 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY D0.0000 C20.7407 | shop=true unit=true | Stock adjustment");

    private static final List<String> MIXED_COUNT = List.of(
            "OPENING_STOCK | Stock adjustment | INVENTORY D200.0000 C0.0000 | shop=true unit=true | Stock adjustment",
            "OPENING_STOCK | Stock adjustment | OPENING_BALANCE_EQUITY D0.0000 C200.0000 | shop=true unit=true | Stock adjustment",
            "OPENING_STOCK | Stock adjustment | INVENTORY D1200.0000 C0.0000 | shop=true unit=true | Stock adjustment",
            "OPENING_STOCK | Stock adjustment | OPENING_BALANCE_EQUITY D0.0000 C1200.0000 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY_LOSS D40.0000 C0.0000 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY D0.0000 C40.0000 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY D600.0000 C0.0000 | shop=true unit=true | Stock adjustment",
            "STOCK_ADJUSTMENT | Stock adjustment | INVENTORY_GAIN D0.0000 C600.0000 | shop=true unit=true | Stock adjustment");

    // ------------------------------------------------------------------ helpers

    /** The organization's whole journal as text, in posting order: source type, memo, then each line's role, amounts and tags. */
    private List<String> journal() {
        return jdbc.queryForList("""
                SELECT e.source_doc_type || ' | ' || coalesce(e.memo, '-') || ' | ' || coalesce(a.role, a.code) || ' D' || l.debit || ' C' || l.credit
                       || ' | shop=' || (l.location_id = ?) || ' unit=' || (l.org_unit_id = ?)
                       || coalesce(' | ' || l.description, '') AS line
                FROM accounting.journal_entry e
                JOIN accounting.journal_line l ON l.journal_entry_id = e.id
                JOIN accounting.account a ON a.id = l.account_id
                WHERE e.organization_id = ?
                ORDER BY e.created_at, e.id, l.line_no
                """, String.class, shop, unit, org);
    }

    private void adjust(UUID product, String quantity, String unitCost, String reason) throws Exception {
        send("/api/v1/inventory/adjustments", """
                {"locationId":"%s","productId":"%s","quantity":%s,"unitCost":%s,"reasonCode":"%s","occurredAt":"%s"}"""
                .formatted(shop, product, quantity, unitCost, reason, Instant.now().minus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS)));
    }

    private String send(String path, String body) throws Exception {
        var request = post(path).header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON);
        MvcResult result = mvc.perform(body == null ? request : request.content(body)).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isLessThan(300);
        return result.getResponse().getContentAsString();
    }
}
