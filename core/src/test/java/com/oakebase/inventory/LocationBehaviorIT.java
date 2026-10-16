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
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Core plan 25c: what a location's capabilities and settings do to the stock ledger.
 *
 * <ul>
 *   <li><strong>{@code HOLD_STOCK} guards arrivals only</strong> - a receipt-like adjustment or a transfer's
 *       destination is refused where the capability is off, while stock can always leave (rule 18);</li>
 *   <li><strong>the ledger stamps</strong> the org unit that answered for the location when a row was posted, and
 *       a reorganization changes only the rows posted afterwards (rule 19);</li>
 *   <li><strong>the settings endpoint</strong> is optimistic-locked from the very first save and needs authority over
 *       the location's <em>container</em>, not the location (rule 21);</li>
 *   <li><strong>the archive guard</strong> refuses to strand stock, an order's reservation or an open transfer, and
 *       names which.</li>
 * </ul>
 *
 * <p>The tree is seeded with raw SQL, so a bug in the organization services cannot make these agree with themselves.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("location behavior in inventory")
class LocationBehaviorIT extends AbstractIntegrationTest {

    private static final UUID NIL_BATCH = UUID.fromString("00000000-0000-0000-0000-000000000000");
    private static final String READ = "INVENTORY.READ";
    private static final String ADJUST = "INVENTORY.ADJUST";
    private static final String SETTINGS = "INVENTORY.SETTINGS_MANAGE";
    private static final String DISPATCH = "INVENTORY.TRANSFER_DISPATCH";
    private static final String REQUEST = "INVENTORY.TRANSFER_REQUEST";
    private static final String LOCATION_MANAGE = "ORGANIZATION.LOCATION_MANAGE";
    private static final String LOCATION_READ = "ORGANIZATION.LOCATION_READ";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    private UUID org;
    private UUID unitA;
    private UUID unitB;
    private UUID stockLocation;       // stockLocation under unit A, sells nothing, holds stock
    private UUID backRoom;    // sub-location of stockLocation with no unit of its own
    private UUID shop;        // store, no org unit
    private UUID office;      // holds nothing
    private UUID product;
    private String admin;
    private String shopManager;
    private String stockLocationManager;

    @BeforeEach
    void seed() {
        org = TestIdentities.organization(jdbc, "LBH");
        TestIdentities.withBooks(jdbc, org);
        TestIdentities.transitLocation(jdbc, org);
        unitA = TestIdentities.orgUnit(jdbc, org, "UA", null);
        unitB = TestIdentities.orgUnit(jdbc, org, "UB", null);
        stockLocation = TestIdentities.location(jdbc, org, "DEP", null, unitA, "WAREHOUSE", "HOLD_STOCK", "RECEIVE");
        backRoom = TestIdentities.location(jdbc, org, "BAK", stockLocation, null, "STOCK_ROOM", "HOLD_STOCK");
        shop = TestIdentities.location(jdbc, org, "SHP", null, null, "STORE", "HOLD_STOCK", "SELL", "RECEIVE");
        office = TestIdentities.location(jdbc, org, "OFC", null, null, "OFFICE");
        UUID uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id",
                UUID.class, UniqueCode.of("L"));
        product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, 'MILK', 'Milk', ?) RETURNING id""", UUID.class, org, uom);

        admin = bearer(grant("ORGANIZATION", org, READ, ADJUST, SETTINGS, DISPATCH, REQUEST, "INVENTORY.TRANSFER_RECEIVE",
                LOCATION_READ, LOCATION_MANAGE));
        // Runs the shop: may count and adjust stock there and read the location - but the shop is not "his" container.
        shopManager = bearer(grant("LOCATION", shop, READ, ADJUST, SETTINGS, LOCATION_READ));
        // Manages the stock location's contents and settings. The container of the back room is the stock location.
        stockLocationManager = bearer(grant("LOCATION", stockLocation, READ, ADJUST, SETTINGS, LOCATION_READ));
    }

    // ------------------------------------------------------------------ HOLD_STOCK

    @Test
    @DisplayName("stock cannot arrive where HOLD_STOCK is off: a positive adjustment and a transfer destination are refused")
    void arrivalsRefusedWithoutCapability() throws Exception {
        MvcResult in = adjust(admin, office, "5", "OPENING_BALANCE");
        assertThat(in.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(in)).isEqualTo("INVENTORY.LOCATION_CANNOT_HOLD_STOCK");
        assertThat(message(in)).contains("Locations");
        assertThat(movements(office)).as("nothing was written").isZero();

        assertThat(adjust(admin, stockLocation, "10", "OPENING_BALANCE").getResponse().getStatus()).isEqualTo(201);
        MvcResult send = send(admin, "/api/v1/stock-transfers", """
                {"mode":"SEND","fromLocationId":"%s","toLocationId":"%s",
                 "lines":[{"productId":"%s","quantity":4}]}""".formatted(stockLocation, office, product));
        assertThat(send.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(send)).isEqualTo("INVENTORY.LOCATION_CANNOT_HOLD_STOCK");
        assertThat(onHand(stockLocation)).as("the refused transfer took nothing").isEqualByComparingTo("10");
    }

    @Test
    @DisplayName("switching HOLD_STOCK off never strands stock: it can still leave, nothing new can arrive")
    void stockCanAlwaysLeave() throws Exception {
        assertThat(adjust(admin, stockLocation, "10", "OPENING_BALANCE").getResponse().getStatus()).isEqualTo(201);
        jdbc.update("DELETE FROM organization.location_capability WHERE location_id = ? AND capability = 'HOLD_STOCK'",
                stockLocation);

        assertThat(adjust(admin, stockLocation, "5", "OPENING_BALANCE").getResponse().getStatus())
                .as("arrival refused").isEqualTo(409);
        assertThat(adjust(admin, stockLocation, "-3", "WASTAGE").getResponse().getStatus())
                .as("an issue still works").isEqualTo(201);
        MvcResult send = send(admin, "/api/v1/stock-transfers", """
                {"mode":"SEND","fromLocationId":"%s","toLocationId":"%s",
                 "lines":[{"productId":"%s","quantity":4}]}""".formatted(stockLocation, shop, product));
        assertThat(send.getResponse().getStatus()).as("a transfer out still works").isEqualTo(201);
        assertThat(onHand(stockLocation)).isEqualByComparingTo("3");
    }

    @Test
    @DisplayName("stock already on the road is received even if the destination stopped holding stock meanwhile")
    void onTheRoadIsNotStranded() throws Exception {
        assertThat(adjust(admin, stockLocation, "10", "OPENING_BALANCE").getResponse().getStatus()).isEqualTo(201);
        MvcResult send = send(admin, "/api/v1/stock-transfers", """
                {"mode":"SEND","fromLocationId":"%s","toLocationId":"%s",
                 "lines":[{"productId":"%s","quantity":4}]}""".formatted(stockLocation, shop, product));
        assertThat(send.getResponse().getStatus()).isEqualTo(201);
        String transferId = json.readTree(send.getResponse().getContentAsString()).get("id").stringValue();

        jdbc.update("DELETE FROM organization.location_capability WHERE location_id = ? AND capability = 'HOLD_STOCK'", shop);
        MvcResult received = send(admin, "/api/v1/stock-transfers/" + transferId + "/receive", "{}");
        assertThat(received.getResponse().getStatus()).as(received.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(onHand(shop)).isEqualByComparingTo("4");
    }

    @Test
    @DisplayName("the transit location, which holds stock between dispatch and receipt, is not blocked by the check")
    void transitStillWorks() throws Exception {
        assertThat(adjust(admin, stockLocation, "10", "OPENING_BALANCE").getResponse().getStatus()).isEqualTo(201);
        MvcResult send = send(admin, "/api/v1/stock-transfers", """
                {"mode":"SEND","fromLocationId":"%s","toLocationId":"%s",
                 "lines":[{"productId":"%s","quantity":6}]}""".formatted(stockLocation, shop, product));
        assertThat(send.getResponse().getStatus()).isEqualTo(201);
        UUID transit = jdbc.queryForObject(
                "SELECT id FROM organization.location WHERE organization_id = ? AND usage = 'TRANSIT'", UUID.class, org);
        assertThat(onHand(transit)).isEqualByComparingTo("6");
    }

    @Test
    @DisplayName("the inventory picker leaves out locations that cannot hold stock")
    void pickerOmitsNonHolders() throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/inventory/locations").param("organizationId", org.toString())
                .header(HttpHeaders.AUTHORIZATION, admin)).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        List<String> ids = json.readTree(result.getResponse().getContentAsString()).valueStream()
                .map(node -> node.get("id").stringValue()).toList();
        assertThat(ids).contains(stockLocation.toString(), shop.toString(), backRoom.toString())
                .doesNotContain(office.toString());
    }

    // ------------------------------------------------------------------ stamp

    @Test
    @DisplayName("a movement is stamped with the org unit that answered for its location, and a reorganization changes only later rows")
    void movementsAreStamped() throws Exception {
        assertThat(adjust(admin, stockLocation, "10", "OPENING_BALANCE").getResponse().getStatus()).isEqualTo(201);
        assertThat(adjust(admin, backRoom, "2", "OPENING_BALANCE").getResponse().getStatus()).isEqualTo(201);
        assertThat(adjust(admin, shop, "3", "OPENING_BALANCE").getResponse().getStatus()).isEqualTo(201);

        assertThat(stamp(stockLocation)).as("its own unit").isEqualTo(unitA);
        assertThat(stamp(backRoom)).as("inherited from the stockLocation").isEqualTo(unitA);
        assertThat(stamp(shop)).as("no unit anywhere above it").isNull();

        jdbc.update("UPDATE organization.location SET operated_by_org_unit_id = ? WHERE id = ?", unitB, stockLocation);
        assertThat(adjust(admin, stockLocation, "1", "OPENING_BALANCE").getResponse().getStatus()).isEqualTo(201);

        List<UUID> stamps = jdbc.queryForList(
                "SELECT org_unit_id FROM inventory.stock_movement WHERE location_id = ? ORDER BY created_at, id",
                UUID.class, stockLocation);
        assertThat(stamps).as("the old row still says A, the new one B").containsExactly(unitA, unitB);
        assertThat(stamp(backRoom)).as("the back room follows its container").isEqualTo(unitA);
    }

    // ------------------------------------------------------------------ settings

    @Test
    @DisplayName("settings: absent reads as the default at version 0; the first save creates version 1; a stale or missing If-Match is refused")
    void settingsLifecycle() throws Exception {
        String path = "/api/v1/inventory/locations/" + shop + "/settings";

        MvcResult first = mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, admin)).andReturn();
        assertThat(first.getResponse().getStatus()).isEqualTo(200);
        assertThat(first.getResponse().getHeader(HttpHeaders.ETAG)).isEqualTo("\"0\"");
        JsonNode defaults = json.readTree(first.getResponse().getContentAsString());
        assertThat(defaults.get("allowNegativeStock").asBoolean()).isFalse();
        assertThat(defaults.get("version").asLong()).isZero();

        MvcResult missing = mvc.perform(put(path).header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"allowNegativeStock\":true}")).andReturn();
        assertThat(missing.getResponse().getStatus()).isEqualTo(428);

        MvcResult created = putSettings(admin, shop, "\"0\"", true);
        assertThat(created.getResponse().getStatus()).isEqualTo(200);
        assertThat(created.getResponse().getHeader(HttpHeaders.ETAG)).isEqualTo("\"1\"");

        MvcResult stale = putSettings(admin, shop, "\"0\"", false);
        assertThat(stale.getResponse().getStatus()).isEqualTo(412);
        assertThat(code(stale)).isEqualTo("COMMON.VERSION_CONFLICT");

        MvcResult updated = putSettings(admin, shop, "\"1\"", false);
        assertThat(updated.getResponse().getStatus()).isEqualTo(200);
        assertThat(updated.getResponse().getHeader(HttpHeaders.ETAG)).isEqualTo("\"2\"");

        assertThat(jdbc.queryForList("""
                SELECT after_state ->> 'to' FROM platform.audit_log
                WHERE action = 'INVENTORY.LOCATION_SETTING_CHANGED' AND entity_id = ? ORDER BY occurred_at, id
                """, String.class, shop)).containsExactly("true", "false");
    }

    @Test
    @DisplayName("allowing negative stock changes what an issue may do - and only at that location")
    void negativeStockSettingTakesEffect() throws Exception {
        assertThat(adjust(admin, shop, "2", "OPENING_BALANCE").getResponse().getStatus()).isEqualTo(201);
        assertThat(adjust(admin, stockLocation, "2", "OPENING_BALANCE").getResponse().getStatus()).isEqualTo(201);

        MvcResult refused = adjust(admin, shop, "-5", "WASTAGE");
        assertThat(refused.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(refused)).isEqualTo("INVENTORY.INSUFFICIENT_STOCK");

        assertThat(putSettings(admin, shop, "\"0\"", true).getResponse().getStatus()).isEqualTo(200);
        assertThat(adjust(admin, shop, "-5", "WASTAGE").getResponse().getStatus()).isEqualTo(201);
        assertThat(onHand(shop)).isEqualByComparingTo("-3");
        assertThat(adjust(admin, stockLocation, "-5", "WASTAGE").getResponse().getStatus())
                .as("the stockLocation did not change").isEqualTo(409);
    }

    @Test
    @DisplayName("changing a setting needs authority over the location's container, not over the location itself")
    void settingsNeedContainerAuthority() throws Exception {
        // The shop's own manager holds SETTINGS_MANAGE at the shop, but the shop's container is the organization.
        MvcResult ownManager = putSettings(shopManager, shop, "\"0\"", true);
        assertThat(ownManager.getResponse().getStatus()).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM inventory.location_setting WHERE location_id = ?",
                Integer.class, shop)).as("nothing was written").isZero();

        // The stock location's manager is at the container of the back room, but may not LOOSEN it beyond what the stock location
        // itself allows: that would let him enable negative stock for himself through a back room (rules 18, 21).
        assertThat(putSettings(stockLocationManager, backRoom, "\"0\"", true).getResponse().getStatus()).isEqualTo(403);
        // Once the stock location's own container (the organization admin) permits it at the stock location, the manager may pass it on.
        assertThat(putSettings(admin, stockLocation, "\"0\"", true).getResponse().getStatus()).isEqualTo(200);
        assertThat(putSettings(stockLocationManager, backRoom, "\"0\"", true).getResponse().getStatus()).isEqualTo(200);
        // ...and never the stock location's own, whose container is its org unit / the organization.
        assertThat(putSettings(stockLocationManager, stockLocation, "\"1\"", false).getResponse().getStatus()).isEqualTo(403);

        // Reading needs only INVENTORY.READ at the location; an unrelated location is a 404 (rule 16).
        assertThat(mvc.perform(get("/api/v1/inventory/locations/" + shop + "/settings")
                .header(HttpHeaders.AUTHORIZATION, shopManager)).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(get("/api/v1/inventory/locations/" + shop + "/settings")
                .header(HttpHeaders.AUTHORIZATION, stockLocationManager)).andReturn().getResponse().getStatus()).isEqualTo(404);
    }

    // ------------------------------------------------------------------ archive guard

    @Test
    @DisplayName("a location holding stock cannot be archived; the refusal names why, and clears once the stock is gone")
    void archiveRefusedWhileStockRemains() throws Exception {
        assertThat(adjust(admin, shop, "4", "OPENING_BALANCE").getResponse().getStatus()).isEqualTo(201);

        MvcResult refused = send(admin, "/api/v1/locations/" + shop + "/archive", null);
        assertThat(refused.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(refused)).isEqualTo("LOCATION.IN_USE");
        assertThat(message(refused)).contains("1 product still holds stock here");

        assertThat(adjust(admin, shop, "-4", "WASTAGE").getResponse().getStatus()).isEqualTo(201);
        assertThat(send(admin, "/api/v1/locations/" + shop + "/archive", null).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("an active reservation and an open transfer each block archiving, and are named")
    void archiveRefusedForReservationAndOpenTransfer() throws Exception {
        jdbc.update("""
                INSERT INTO inventory.stock_reservation
                    (location_id, product_id, quantity, source_doc_type, source_doc_id, source_doc_line_id, expires_at)
                VALUES (?, ?, 1, 'SALES_ORDER', uuidv7(), uuidv7(), now() + interval '1 day')
                """, backRoom, product);
        MvcResult reserved = send(admin, "/api/v1/locations/" + backRoom + "/archive", null);
        assertThat(reserved.getResponse().getStatus()).isEqualTo(409);
        assertThat(message(reserved)).contains("stock set aside here");
        jdbc.update("UPDATE inventory.stock_reservation SET status = 'RELEASED' WHERE location_id = ?", backRoom);

        assertThat(adjust(admin, stockLocation, "5", "OPENING_BALANCE").getResponse().getStatus()).isEqualTo(201);
        MvcResult requested = send(admin, "/api/v1/stock-transfers", """
                {"mode":"REQUEST","fromLocationId":"%s","toLocationId":"%s",
                 "lines":[{"productId":"%s","quantity":1}]}""".formatted(stockLocation, shop, product));
        assertThat(requested.getResponse().getStatus()).isEqualTo(201);

        MvcResult open = send(admin, "/api/v1/locations/" + shop + "/archive", null);
        assertThat(open.getResponse().getStatus()).isEqualTo(409);
        assertThat(message(open)).contains("stock transfer is still open");
        assertThat(code(open)).isEqualTo("LOCATION.IN_USE");
    }

    // ------------------------------------------------------------------ helpers

    private UUID grant(String scopeType, UUID scopeId, String... permissions) {
        UUID account = TestIdentities.account(jdbc, "actor", org);
        UUID role = TestIdentities.role(jdbc, "LB", "Role", org, permissions);
        TestIdentities.assign(jdbc, account, role, scopeType, scopeId);
        return account;
    }

    private String bearer(UUID account) {
        return "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    private MvcResult adjust(String actor, UUID place, String quantity, String reason) throws Exception {
        return send(actor, "/api/v1/inventory/adjustments", """
                {"locationId":"%s","productId":"%s","quantity":%s,"unitCost":10,"reasonCode":"%s"}"""
                .formatted(place, product, quantity, reason));
    }

    private MvcResult send(String actor, String path, String body) throws Exception {
        MockHttpServletRequestBuilder request = post(path).header(HttpHeaders.AUTHORIZATION, actor)
                .header("Idempotency-Key", UUID.randomUUID().toString());
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request).andReturn();
    }

    private MvcResult putSettings(String actor, UUID place, String ifMatch, boolean allowNegative) throws Exception {
        return mvc.perform(put("/api/v1/inventory/locations/" + place + "/settings")
                .header(HttpHeaders.AUTHORIZATION, actor).header(HttpHeaders.IF_MATCH, ifMatch)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"allowNegativeStock\":%s}".formatted(allowNegative))).andReturn();
    }

    private String code(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString()).path("code").stringValue();
    }

    private String message(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString()).path("message").stringValue();
    }

    private BigDecimal onHand(UUID place) {
        List<BigDecimal> rows = jdbc.queryForList("""
                SELECT quantity_on_hand FROM inventory.stock_balance
                WHERE location_id = ? AND product_id = ? AND batch_id = ?""",
                BigDecimal.class, place, product, NIL_BATCH);
        return rows.isEmpty() ? BigDecimal.ZERO : rows.getFirst();
    }

    private int movements(UUID place) {
        return jdbc.queryForObject("SELECT count(*) FROM inventory.stock_movement WHERE location_id = ?",
                Integer.class, place);
    }

    /** The org unit on the most recent movement at the place. */
    private UUID stamp(UUID place) {
        return jdbc.queryForObject("""
                SELECT org_unit_id FROM inventory.stock_movement WHERE location_id = ?
                ORDER BY created_at DESC, id DESC LIMIT 1""", UUID.class, place);
    }

}
