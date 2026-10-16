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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Core plan 28, through the real endpoints and read back with raw SQL: the variance is computed from the ledger as of
 * the moment the shelf was counted, uncounted is not zero, the whole count posts as one journal entry, and every refusal
 * leaves nothing behind. Dates are relative to the real clock because the date rule (plan 27) is.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("stock counts")
class StockCountApiIT extends AbstractIntegrationTest {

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
    private UUID other;
    private UUID milk;
    private UUID ghee;
    private UUID salt;
    private String admin;
    private String counter;       // INVENTORY.COUNT + READ at the shop, but not ADJUST: a blind count
    private String outsider;      // COUNT + READ + ADJUST at the other shop only

    @BeforeEach
    void seed() {
        admin = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        org = TestIdentities.organization(jdbc, "SCT");
        TestIdentities.withBooks(jdbc, org);
        TestIdentities.transitLocation(jdbc, org);
        unit = TestIdentities.orgUnit(jdbc, org, "U", null);
        shop = TestIdentities.location(jdbc, org, "SH", null, unit, "STORE", "HOLD_STOCK", "SELL", "RECEIVE");
        other = TestIdentities.location(jdbc, org, "OT", null, null, "STORE", "HOLD_STOCK", "SELL", "RECEIVE");
        UUID uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id", UUID.class, UniqueCode.of("L"));
        milk = product("MILK", uom);
        ghee = product("GHEE", uom);
        salt = product("SALT", uom);
        counter = actor(shop, "INVENTORY.COUNT", "INVENTORY.READ");
        outsider = actor(other, "INVENTORY.COUNT", "INVENTORY.READ", "INVENTORY.ADJUST");
    }

    private UUID product(String code, UUID uom) {
        return jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, ?, ?) RETURNING id",
                UUID.class, org, UniqueCode.of(code), code, uom);
    }

    private String actor(UUID place, String... permissions) {
        UUID account = TestIdentities.account(jdbc, "counter", org);
        UUID role = TestIdentities.role(jdbc, "CT", "Counter", org, permissions);
        TestIdentities.assign(jdbc, account, role, "LOCATION", place);
        return "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    // ------------------------------------------------------------------ prefill, blind count, the sheet

    @Test
    @DisplayName("prefill lists what the books hold, uncounted; an administrator sees the book quantity, a counter does not (blind)")
    void prefillAndBlindCount() throws Exception {
        stock(milk, "10", "20"); stock(ghee, "4", "300");
        JsonNode created = json.readTree(ok(open(admin, shop, "ALL_STOCKED", ago(1), "[]")));

        assertThat(created.get("lines")).hasSize(2);
        assertThat(created.get("status").stringValue()).isEqualTo("DRAFT");
        assertThat(created.get("countNo").stringValue()).startsWith("CNT-");
        assertThat(created.get("bookQuantityVisible").asBoolean()).isTrue();
        assertThat(created.get("lines").get(0).get("countedQuantity").isNull()).as("starts uncounted").isTrue();
        assertThat(created.get("lines").valueStream().map(l -> l.get("expectedQuantity").asDecimal()).toList())
                .anySatisfy(q -> assertThat(q).isEqualByComparingTo("10"));

        String id = created.get("id").stringValue();
        JsonNode blind = json.readTree(read(counter, "/api/v1/stock-counts/" + id));
        assertThat(blind.get("bookQuantityVisible").asBoolean()).isFalse();
        assertThat(blind.get("lines").get(0).get("expectedQuantity").isNull()).isTrue();
        assertThat(blind.get("lines").get(0).get("variance").isNull()).isTrue();
    }

    // ------------------------------------------------------------------ the variance is as of counted-at

    @Test
    @DisplayName("sales after the count started do not distort it; a movement dated before the count is part of the book quantity")
    void expectedIsAsOfCountedAt() throws Exception {
        stock(milk, "10", "20", ago(3));
        adjust(shop, milk, "-1", "WASTAGE", ago(2).plus(12, ChronoUnit.HOURS));   // before the count (36 h ago)
        Instant countedAt = ago(1);
        adjust(shop, milk, "-3", "WASTAGE", Instant.now().minusSeconds(60));       // after the count: a sale in all but name

        String id = id(open(admin, shop, "NONE", countedAt, lineJson(milk, "8")));
        JsonNode preview = json.readTree(read(admin, "/api/v1/stock-counts/" + id));
        assertThat(preview.get("lines").get(0).get("expectedQuantity").asDecimal()).as("10 - 1, not 10 - 1 - 3").isEqualByComparingTo("9");
        assertThat(preview.get("lines").get(0).get("variance").asDecimal()).isEqualByComparingTo("-1");

        JsonNode posted = json.readTree(ok(send(admin, post("/api/v1/stock-counts/" + id + "/post"), null)));
        assertThat(posted.get("status").stringValue()).isEqualTo("POSTED");
        assertThat(onHand(shop, milk)).as("10 - 1 - 3 already gone, minus the count's 1").isEqualByComparingTo("5");
        assertThat(posted.get("lines").get(0).get("variance").asDecimal()).isEqualByComparingTo("-1");
    }

    // ------------------------------------------------------------------ posting

    @Test
    @DisplayName("gain, loss, exact and uncounted: one journal entry, right accounts and tags; uncounted untouched; explicit 0 writes off")
    void postsOneEntry() throws Exception {
        stock(milk, "10", "20"); stock(ghee, "4", "300"); stock(salt, "7", "5");
        String id = id(open(admin, shop, "NONE", ago(1),
                "[" + String.join(",", lineJson(milk, "8"), lineJson(ghee, "6"), lineJson(salt, null)) + "]"));
        ok(send(admin, post("/api/v1/stock-counts/" + id + "/post"), null));

        assertThat(onHand(shop, milk)).as("loss of 2").isEqualByComparingTo("8");
        assertThat(onHand(shop, ghee)).as("gain of 2").isEqualByComparingTo("6");
        assertThat(onHand(shop, salt)).as("uncounted is left alone").isEqualByComparingTo("7");

        List<Map<String, Object>> lines = jdbc.queryForList("""
                SELECT a.role, l.debit, l.credit, l.location_id, l.org_unit_id, e.id AS entry
                FROM accounting.journal_entry e JOIN accounting.journal_line l ON l.journal_entry_id = e.id
                JOIN accounting.account a ON a.id = l.account_id
                WHERE e.organization_id = ? AND e.source_doc_id = ?::uuid ORDER BY l.line_no""", org, id);
        assertThat(lines).hasSize(4);
        assertThat(lines.stream().map(l -> l.get("entry")).distinct()).as("ONE entry for the whole count").hasSize(1);
        assertThat(lines.stream().map(l -> (String) l.get("role")).toList())
                .containsExactlyInAnyOrder("INVENTORY", "INVENTORY_GAIN", "INVENTORY_LOSS", "INVENTORY");
        assertThat(lines).allSatisfy(l -> {
            assertThat(l.get("location_id")).isEqualTo(shop);
            assertThat(l.get("org_unit_id")).isEqualTo(unit);
        });
        BigDecimal debits = lines.stream().map(l -> (BigDecimal) l.get("debit")).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(debits).as("loss 2 x 20 + gain 2 x 300").isEqualByComparingTo("640");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM inventory.stock_movement WHERE source_doc_id = ?::uuid AND source_doc_type = 'STOCK_COUNT'",
                Integer.class, id)).isEqualTo(2);
        // Test 2: the ledger replays to the balances after a count.
        for (UUID product : List.of(milk, ghee, salt)) {
            assertThat(jdbc.queryForObject("SELECT coalesce(sum(quantity), 0) FROM inventory.stock_movement WHERE location_id = ? AND product_id = ?",
                    BigDecimal.class, shop, product)).isEqualByComparingTo(onHand(shop, product));
        }
    }

    @Test
    @DisplayName("an explicit 0 writes a product off, with the reason the line gave")
    void explicitZeroWritesOff() throws Exception {
        stock(milk, "10", "20");
        String id = id(open(admin, shop, "NONE", ago(1), "[{\"productId\":\"" + milk + "\",\"countedQuantity\":0,\"reason\":\"EXPIRY\"}]"));
        ok(send(admin, post("/api/v1/stock-counts/" + id + "/post"), null));
        assertThat(onHand(shop, milk)).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("SELECT reason_code FROM inventory.stock_movement WHERE source_doc_id = ?::uuid", String.class, id))
                .isEqualTo("EXPIRY");
    }

    @Test
    @DisplayName("more found than the books hold, with no average cost, needs a unit cost - and writes nothing without it")
    void gainNeedsACost() throws Exception {
        String id = id(open(admin, shop, "NONE", ago(1), lineJson(milk, "5")));
        MvcResult refused = send(admin, post("/api/v1/stock-counts/" + id + "/post"), null);
        assertThat(code(refused)).isEqualTo("INVENTORY.COUNT_UNIT_COST_REQUIRED");
        assertThat(movements()).isZero();

        ok(send(admin, put("/api/v1/stock-counts/" + id + "/lines").header(HttpHeaders.IF_MATCH, "\"0\""),
                "{\"lines\":[{\"productId\":\"" + milk + "\",\"countedQuantity\":5,\"unitCost\":12}]}"));
        ok(send(admin, post("/api/v1/stock-counts/" + id + "/post"), null));
        assertThat(onHand(shop, milk)).isEqualByComparingTo("5");
        assertThat(jdbc.queryForObject("SELECT avg_unit_cost FROM inventory.stock_balance WHERE location_id = ? AND product_id = ?",
                BigDecimal.class, shop, milk)).isEqualByComparingTo("12");
    }

    // ------------------------------------------------------------------ refusals leave nothing behind

    @Test
    @DisplayName("nothing counted cannot be posted; a closed period and a far-future date are refused with nothing written")
    void refusals() throws Exception {
        stock(milk, "10", "20");
        String empty = id(open(admin, shop, "ALL_STOCKED", ago(1), "[]"));
        assertThat(code(send(admin, post("/api/v1/stock-counts/" + empty + "/post"), null))).isEqualTo("INVENTORY.COUNT_EMPTY");

        String id = id(open(admin, shop, "NONE", ago(1), lineJson(milk, "8")));
        jdbc.update("UPDATE accounting.fiscal_period SET status = 'CLOSED' WHERE fiscal_year_id IN "
                + "(SELECT id FROM accounting.fiscal_year WHERE organization_id = ?)", org);
        int before = movements();
        assertThat(code(send(admin, post("/api/v1/stock-counts/" + id + "/post"), null))).isEqualTo("ACCOUNTING.PERIOD_CLOSED");
        assertThat(movements()).isEqualTo(before);
        assertThat(onHand(shop, milk)).isEqualByComparingTo("10");
        jdbc.update("UPDATE accounting.fiscal_period SET status = 'OPEN' WHERE fiscal_year_id IN "
                + "(SELECT id FROM accounting.fiscal_year WHERE organization_id = ?)", org);

        assertThat(code(open(admin, shop, "NONE", Instant.now().plus(5, ChronoUnit.DAYS), "[]"))).isEqualTo("COMMON.DATE_TOO_FAR_AHEAD");
    }

    @Test
    @DisplayName("a gain at a location that cannot hold stock is refused; a loss there is fine - stock can always leave")
    void holdStockOnlyForGains() throws Exception {
        stock(milk, "10", "20");
        jdbc.update("DELETE FROM organization.location_capability WHERE location_id = ? AND capability = 'HOLD_STOCK'", shop);
        String gain = id(open(admin, shop, "NONE", ago(1), lineJson(milk, "12")));
        assertThat(code(send(admin, post("/api/v1/stock-counts/" + gain + "/post"), null))).isEqualTo("INVENTORY.LOCATION_CANNOT_HOLD_STOCK");
        String loss = id(open(admin, shop, "NONE", ago(1), lineJson(milk, "9")));
        ok(send(admin, post("/api/v1/stock-counts/" + loss + "/post"), null));
        assertThat(onHand(shop, milk)).isEqualByComparingTo("9");
    }

    // ------------------------------------------------------------------ idempotency, immutability, concurrency of edits

    @Test
    @DisplayName("a replayed post key books once; a second post is refused; a posted count cannot be edited or cancelled")
    void postOnce() throws Exception {
        stock(milk, "10", "20");
        String id = id(open(admin, shop, "NONE", ago(1), lineJson(milk, "8")));
        String key = UUID.randomUUID().toString();
        ok(sendWithKey(admin, post("/api/v1/stock-counts/" + id + "/post"), null, key));
        ok(sendWithKey(admin, post("/api/v1/stock-counts/" + id + "/post"), null, key));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM inventory.stock_movement WHERE source_doc_id = ?::uuid", Integer.class, id)).isEqualTo(1);

        assertThat(code(send(admin, post("/api/v1/stock-counts/" + id + "/post"), null))).isEqualTo("INVENTORY.COUNT_NOT_DRAFT");
        assertThat(code(send(admin, post("/api/v1/stock-counts/" + id + "/cancel"), null))).isEqualTo("INVENTORY.COUNT_NOT_DRAFT");
        assertThat(code(send(admin, put("/api/v1/stock-counts/" + id + "/lines").header(HttpHeaders.IF_MATCH, "\"1\""),
                "{\"lines\":[]}"))).isEqualTo("INVENTORY.COUNT_NOT_DRAFT");
    }

    @Test
    @DisplayName("replacing the sheet needs If-Match (428 without, 412 when stale)")
    void sheetEditsAreVersioned() throws Exception {
        String id = id(open(admin, shop, "NONE", ago(1), "[]"));
        String body = "{\"lines\":[{\"productId\":\"" + milk + "\",\"countedQuantity\":1}]}";
        assertThat(send(admin, put("/api/v1/stock-counts/" + id + "/lines"), body).getResponse().getStatus()).isEqualTo(428);
        ok(send(admin, put("/api/v1/stock-counts/" + id + "/lines").header(HttpHeaders.IF_MATCH, "\"0\""), body));
        assertThat(send(admin, put("/api/v1/stock-counts/" + id + "/lines").header(HttpHeaders.IF_MATCH, "\"0\""), body)
                .getResponse().getStatus()).isEqualTo(412);
    }

    // ------------------------------------------------------------------ authorization (tests 6)

    @Test
    @DisplayName("a counter without ADJUST may count but not post; someone at another location gets a 404 by direct id")
    void authorization() throws Exception {
        stock(milk, "10", "20");
        String id = id(open(counter, shop, "NONE", ago(1), lineJson(milk, "8")));
        assertThat(send(counter, post("/api/v1/stock-counts/" + id + "/post"), null).getResponse().getStatus()).isEqualTo(403);
        assertThat(movements()).isEqualTo(1);   // only the opening stock

        assertThat(send(outsider, get("/api/v1/stock-counts/" + id), null).getResponse().getStatus()).isEqualTo(404);
        assertThat(send(outsider, post("/api/v1/stock-counts/" + id + "/post"), null).getResponse().getStatus()).isEqualTo(404);
        assertThat(code(send(outsider, post("/api/v1/stock-counts/" + id + "/post"), null)))
                .isEqualTo(code(send(outsider, post("/api/v1/stock-counts/" + UUID.randomUUID() + "/post"), null)));
        assertThat(open(outsider, shop, "NONE", ago(1), "[]").getResponse().getStatus()).as("cannot open a count at a place they cannot see").isEqualTo(404);
    }

    @Test
    @DisplayName("the list shows the counts at places the caller reaches, newest first, filterable by status")
    void listing() throws Exception {
        String one = id(open(admin, shop, "NONE", ago(2), "[]"));
        String two = id(open(admin, other, "NONE", ago(1), "[]"));
        ok(send(admin, post("/api/v1/stock-counts/" + one + "/cancel"), null));

        assertThat(listIds(admin)).containsExactly(two, one);
        assertThat(listIds(admin, "status", "DRAFT")).containsExactly(two);
        assertThat(listIds(admin, "locationId", shop.toString())).containsExactly(one);
        assertThat(listIds(outsider)).containsExactly(two);
    }

    // ------------------------------------------------------------------ found by the plan-28 audit

    @Test
    @DisplayName("a count opened early can be told when the shelf was really counted; the variance follows that moment")
    void countedAtCanBeCorrectedBeforePosting() throws Exception {
        stock(milk, "10", "20", ago(3));
        Instant opened = ago(1);                      // the draft is opened yesterday...
        String id = id(open(admin, shop, "NONE", opened, lineJson(milk, "7")));
        adjust(shop, milk, "-3", "WASTAGE", Instant.now().minusSeconds(7200));   // ...3 units sell two hours ago...
        // ...and the shelf is really counted one hour ago, finding 7.
        ok(send(admin, put("/api/v1/stock-counts/" + id + "/lines").header(HttpHeaders.IF_MATCH, "\"0\""),
                "{\"countedAt\":\"" + Instant.now().minusSeconds(3600) + "\",\"lines\":[{\"productId\":\"" + milk + "\",\"countedQuantity\":7}]}"));
        JsonNode preview = json.readTree(read(admin, "/api/v1/stock-counts/" + id));
        assertThat(preview.get("lines").get(0).get("variance").asDecimal()).as("7 found where 7 is expected: the sale is not a loss").isEqualByComparingTo("0");
        ok(send(admin, post("/api/v1/stock-counts/" + id + "/post"), null));
        assertThat(onHand(shop, milk)).isEqualByComparingTo("7");
    }

    @Test
    @DisplayName("a movement dated exactly at counted-at is part of the book quantity")
    void boundaryIsInclusive() throws Exception {
        stock(milk, "10", "20", ago(3));
        Instant countedAt = ago(1);
        adjust(shop, milk, "-4", "WASTAGE", countedAt);
        String id = id(open(admin, shop, "NONE", countedAt, lineJson(milk, "6")));
        assertThat(json.readTree(read(admin, "/api/v1/stock-counts/" + id)).get("lines").get(0).get("variance").asDecimal())
                .isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("a count where every line is exact writes nothing - but a closed period still refuses it")
    void exactCountRespectsAClosedPeriod() throws Exception {
        stock(milk, "10", "20");
        String id = id(open(admin, shop, "NONE", ago(1), lineJson(milk, "10")));
        jdbc.update("UPDATE accounting.fiscal_period SET status = 'CLOSED' WHERE fiscal_year_id IN "
                + "(SELECT id FROM accounting.fiscal_year WHERE organization_id = ?)", org);
        assertThat(code(send(admin, post("/api/v1/stock-counts/" + id + "/post"), null))).isEqualTo("ACCOUNTING.PERIOD_CLOSED");
        assertThat(jdbc.queryForObject("SELECT status FROM inventory.stock_count WHERE id = ?::uuid", String.class, id)).isEqualTo("DRAFT");
    }

    @Test
    @DisplayName("two lines for one item in a request are refused, not silently merged")
    void duplicateInRequestRefused() throws Exception {
        MvcResult refused = open(admin, shop, "NONE", ago(1), "[" + lineJson(milk, "5") + "," + lineJson(milk, "3") + "]");
        assertThat(code(refused)).isEqualTo("INVENTORY.COUNT_LINE_INVALID");
    }

    @Test
    @DisplayName("a gain line with a unit cost of 0 falls back to the average, not to a false 'no average cost'")
    void zeroCostFallsBackToTheAverage() throws Exception {
        stock(milk, "10", "20");
        String id = id(open(admin, shop, "NONE", ago(1),
                "[{\"productId\":\"" + milk + "\",\"countedQuantity\":12,\"unitCost\":0}]"));
        ok(send(admin, post("/api/v1/stock-counts/" + id + "/post"), null));
        assertThat(onHand(shop, milk)).isEqualByComparingTo("12");
        assertThat(jdbc.queryForObject("SELECT unit_cost FROM inventory.stock_movement WHERE source_doc_id = ?::uuid", BigDecimal.class, id))
                .isEqualByComparingTo("20");
    }

    @Test
    @DisplayName("COUNT alone is enough to count: open, read and cancel at the location; READ alone can read but not count")
    void countPermissionStandsOnItsOwn() throws Exception {
        String countOnly = actor(shop, "INVENTORY.COUNT");
        String readOnly = actor(shop, "INVENTORY.READ");
        String id = id(open(countOnly, shop, "NONE", ago(1), lineJson(milk, "1")));
        assertThat(send(countOnly, get("/api/v1/stock-counts/" + id), null).getResponse().getStatus()).isEqualTo(200);
        assertThat(send(readOnly, get("/api/v1/stock-counts/" + id), null).getResponse().getStatus()).isEqualTo(200);
        assertThat(open(readOnly, shop, "NONE", ago(1), "[]").getResponse().getStatus()).as("READ cannot open a count").isEqualTo(403);
        ok(send(countOnly, post("/api/v1/stock-counts/" + id + "/cancel"), null));
    }

    @Test
    @DisplayName("prefilling from the books needs ADJUST - a counter who may not see the book quantity may not learn what is stocked either")
    void prefillIsBookInformation() throws Exception {
        stock(milk, "10", "20");
        assertThat(open(counter, shop, "ALL_STOCKED", ago(1), "[]").getResponse().getStatus()).isEqualTo(403);
        String id = id(open(admin, shop, "ALL_STOCKED", ago(1), "[]"));          // the manager prepares the sheet
        // The counter fills it in without ever seeing a book figure.
        ok(send(counter, put("/api/v1/stock-counts/" + id + "/lines").header(HttpHeaders.IF_MATCH, "\"0\""),
                "{\"lines\":[" + lineJson(milk, "9") + "]}"));
    }

    @Test
    @DisplayName("the blind count stays blind everywhere: the sheet, a posted count and the list never carry the book figures")
    void blindEverywhere() throws Exception {
        stock(milk, "10", "20");
        String id = id(open(counter, shop, "NONE", ago(1), lineJson(milk, "8")));
        JsonNode sheet = json.readTree(read(counter, "/api/v1/stock-counts/" + id));
        JsonNode line = sheet.get("lines").get(0);
        assertThat(line.get("expectedQuantity").isNull()).isTrue();
        assertThat(line.get("variance").isNull()).isTrue();
        assertThat(line.get("varianceValue").isNull()).isTrue();

        ok(send(admin, post("/api/v1/stock-counts/" + id + "/post"), null));
        JsonNode posted = json.readTree(read(counter, "/api/v1/stock-counts/" + id));
        assertThat(posted.get("status").stringValue()).isEqualTo("POSTED");
        assertThat(posted.get("lines").get(0).get("variance").isNull()).as("even after posting").isTrue();
        assertThat(posted.get("lines").get(0).get("varianceValue").isNull()).isTrue();

        JsonNode list = json.readTree(read(counter, "/api/v1/stock-counts?organizationId=" + org));
        assertThat(list.get("items").get(0).get("lines")).as("the list carries no lines at all").isEmpty();
        assertThat(list.get("items").get(0).get("lineCount").asInt()).isEqualTo(1);
        assertThat(list.get("items").get(0).get("bookQuantityVisible").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("batch-tracked products are counted per batch; the same product in two batches is two lines")
    void batchesAreCountedSeparately() throws Exception {
        jdbc.update("UPDATE catalog.product SET is_batch_tracked = true, shelf_life_days = 365 WHERE id = ?", ghee);
        UUID b1 = jdbc.queryForObject("INSERT INTO inventory.batch (product_id, batch_no) VALUES (?, 'G-1') RETURNING id", UUID.class, ghee);
        UUID b2 = jdbc.queryForObject("INSERT INTO inventory.batch (product_id, batch_no) VALUES (?, 'G-2') RETURNING id", UUID.class, ghee);
        for (UUID batch : List.of(b1, b2)) {
            ok(send(admin, post("/api/v1/inventory/adjustments"), """
                    {"locationId":"%s","productId":"%s","batchId":"%s","quantity":10,"unitCost":300,"reasonCode":"OPENING_BALANCE","occurredAt":"%s"}"""
                    .formatted(shop, ghee, batch, ago(3))));
        }
        assertThat(code(open(admin, shop, "NONE", ago(1), lineJson(ghee, "5")))).as("a tracked product needs a batch").isEqualTo("INVENTORY.BATCH_REQUIRED");

        String id = id(open(admin, shop, "NONE", ago(1), "[{\"productId\":\"" + ghee + "\",\"batchId\":\"" + b1
                + "\",\"countedQuantity\":7},{\"productId\":\"" + ghee + "\",\"batchId\":\"" + b2 + "\",\"countedQuantity\":12,\"unitCost\":310}]"));
        ok(send(admin, post("/api/v1/stock-counts/" + id + "/post"), null));
        assertThat(jdbc.queryForObject("SELECT quantity_on_hand FROM inventory.stock_balance WHERE location_id = ? AND batch_id = ?", BigDecimal.class, shop, b1))
                .isEqualByComparingTo("7");
        assertThat(jdbc.queryForObject("SELECT quantity_on_hand FROM inventory.stock_balance WHERE location_id = ? AND batch_id = ?", BigDecimal.class, shop, b2))
                .isEqualByComparingTo("12");
    }

    @Test
    @DisplayName("the count keeps the org unit it was opened with: the movements and the journal say it too, after a reorganization (rule 19)")
    void stampSurvivesReorganization() throws Exception {
        stock(milk, "10", "20");
        String id = id(open(admin, shop, "NONE", ago(1), lineJson(milk, "8")));
        UUID elsewhere = TestIdentities.orgUnit(jdbc, org, "EL", null);
        jdbc.update("UPDATE organization.location SET operated_by_org_unit_id = ? WHERE id = ?", elsewhere, shop);
        ok(send(admin, post("/api/v1/stock-counts/" + id + "/post"), null));

        assertThat(jdbc.queryForList("SELECT DISTINCT org_unit_id FROM inventory.stock_movement WHERE source_doc_id = ?::uuid", UUID.class, id))
                .containsOnly(unit);
        assertThat(jdbc.queryForList("""
                SELECT DISTINCT l.org_unit_id FROM accounting.journal_entry e JOIN accounting.journal_line l ON l.journal_entry_id = e.id
                WHERE e.source_doc_id = ?::uuid""", UUID.class, id)).containsOnly(unit);
    }

    @Test
    @DisplayName("a posted count cannot be changed or removed even by SQL, for any role")
    void postedIsImmutableInTheDatabase() throws Exception {
        stock(milk, "10", "20");
        String id = id(open(admin, shop, "NONE", ago(1), lineJson(milk, "8")));
        ok(send(admin, post("/api/v1/stock-counts/" + id + "/post"), null));
        assertThatThrownBy(() -> jdbc.update("UPDATE inventory.stock_count SET memo = 'edited' WHERE id = ?::uuid", id))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM inventory.stock_count WHERE id = ?::uuid", id))
                .hasMessageContaining("append-only");
    }

    // ------------------------------------------------------------------ helpers

    private static Instant ago(int days) {
        return Instant.now().minus(days, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
    }

    private String lineJson(UUID product, String counted) {
        return "{\"productId\":\"" + product + "\"" + (counted == null ? "" : ",\"countedQuantity\":" + counted) + "}";
    }

    private MvcResult open(String bearer, UUID place, String prefill, Instant countedAt, String lines) throws Exception {
        String sheet = lines.startsWith("[") ? lines : "[" + lines + "]";
        return send(bearer, post("/api/v1/stock-counts"), """
                {"locationId":"%s","countedAt":"%s","prefill":"%s","lines":%s}""".formatted(place, countedAt, prefill, sheet));
    }

    private String read(String bearer, String path) throws Exception {
        return ok(send(bearer, get(path), null));
    }

    private MvcResult send(String bearer, MockHttpServletRequestBuilder request, String body) throws Exception {
        return sendWithKey(bearer, request, body, UUID.randomUUID().toString());
    }

    private MvcResult sendWithKey(String bearer, MockHttpServletRequestBuilder request, String body, String key) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", key);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request).andReturn();
    }

    private String ok(MvcResult result) throws Exception {
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isLessThan(300);
        return result.getResponse().getContentAsString();
    }

    private String id(MvcResult created) throws Exception {
        return json.readTree(ok(created)).get("id").stringValue();
    }

    private List<String> listIds(String bearer, String... filters) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/v1/stock-counts")
                .param("organizationId", org.toString());
        for (int i = 0; i < filters.length; i += 2) {
            request.param(filters[i], filters[i + 1]);
        }
        JsonNode page = json.readTree(ok(send(bearer, request, null)));
        return page.get("items").valueStream().map(n -> n.get("id").stringValue()).toList();
    }

    private void stock(UUID product, String quantity, String cost) throws Exception {
        stock(product, quantity, cost, ago(3));
    }

    private void stock(UUID product, String quantity, String cost, Instant at) throws Exception {
        MvcResult result = send(admin, post("/api/v1/inventory/adjustments"), """
                {"locationId":"%s","productId":"%s","quantity":%s,"unitCost":%s,"reasonCode":"OPENING_BALANCE","occurredAt":"%s"}"""
                .formatted(shop, product, quantity, cost, at));
        ok(result);
    }

    private void adjust(UUID place, UUID product, String quantity, String reason, Instant at) throws Exception {
        ok(send(admin, post("/api/v1/inventory/adjustments"), """
                {"locationId":"%s","productId":"%s","quantity":%s,"unitCost":0,"reasonCode":"%s","occurredAt":"%s"}"""
                .formatted(place, product, quantity, reason, at)));
    }

    private BigDecimal onHand(UUID place, UUID product) {
        return jdbc.queryForObject("SELECT coalesce(sum(quantity_on_hand), 0) FROM inventory.stock_balance WHERE location_id = ? AND product_id = ?",
                BigDecimal.class, place, product);
    }

    private int movements() {
        return jdbc.queryForObject("""
                SELECT count(*) FROM inventory.stock_movement m JOIN organization.location l ON l.id = m.location_id
                WHERE l.organization_id = ?""", Integer.class, org);
    }

    private String code(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString()).path("code").stringValue();
    }
}
