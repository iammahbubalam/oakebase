package com.oakebase.inventory;

import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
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
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Core plan 23b: a location holds stock like a stock location, and who may touch it follows the scope of the
 * place — a location role reaches its own location, a stock location role its own stock location, an organization
 * role both, and nobody reaches another place or another organization (404, the answer an unknown id
 * gets — rule 16). The same actors try the same two actions at every place and the whole matrix is
 * asserted, so a check that quietly uses the wrong scope for one kind fails here.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("location access")
class InventoryLocationAccessIT extends AbstractIntegrationTest {

    private static final String READ = "INVENTORY.READ";
    private static final String ADJUST = "INVENTORY.ADJUST";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    private UUID org;
    private UUID shopOne;
    private UUID shopTwo;
    private UUID store;
    private UUID transit;
    private UUID foreignShop;
    private UUID product;

    /** actor name → bearer token */
    private final Map<String, String> actors = new LinkedHashMap<>();

    @BeforeEach
    void seed() {
        org = TestIdentities.organization(jdbc, "SPA");
        TestIdentities.withBooks(jdbc, org);
        UUID otherOrg = TestIdentities.organization(jdbc, "SPB");
        TestIdentities.withBooks(jdbc, otherOrg);
        shopOne = TestIdentities.locationOf(jdbc, "STORE", org, "ONE", "Shop One", null, false);
        shopTwo = TestIdentities.locationOf(jdbc, "STORE", org, "TWO", "Shop Two", null, false);
        store = TestIdentities.locationOf(jdbc, "WAREHOUSE", org, "STORE", "Store", null, false);
        transit = TestIdentities.transitLocation(jdbc, org);
        foreignShop = TestIdentities.locationOf(jdbc, "STORE", otherOrg, "ONE", "Foreign Shop", null, false);
        UUID uom = insert("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre')", UniqueCode.of("L"));
        product = insert("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, 'MILK', 'Milk', ?)", org, uom);

        actors.put("super admin", bearer(TestIdentities.superAdmin(jdbc)));
        actors.put("organization admin", bearer(grant(org, "ORGANIZATION", org, READ, ADJUST)));
        actors.put("manager of shop one", bearer(grant(org, "LOCATION", shopOne, READ, ADJUST)));
        actors.put("storekeeper of the store", bearer(grant(org, "LOCATION", store, READ, ADJUST)));
        actors.put("reader at shop one", bearer(grant(org, "LOCATION", shopOne, READ)));
        actors.put("no roles", bearer(TestIdentities.accountWithoutRoles(jdbc)));
        actors.put("admin of another organization", bearer(grant(otherOrg, "ORGANIZATION", otherOrg, READ, ADJUST)));
    }

    private UUID insert(String sql, Object... args) {
        return jdbc.queryForObject(sql + " RETURNING id", UUID.class, args);
    }

    private UUID grant(UUID accountOrg, String scopeType, UUID scopeId, String... permissions) {
        UUID account = TestIdentities.account(jdbc, "actor", accountOrg);
        UUID role = TestIdentities.role(jdbc, "SP", "Stock role", accountOrg, permissions);
        TestIdentities.assign(jdbc, account, role, scopeType, scopeId);
        return account;
    }

    private String bearer(UUID account) {
        return "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    private int adjust(String actor, UUID place) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/inventory/adjustments")
                .header(HttpHeaders.AUTHORIZATION, actors.get(actor))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"locationId":"%s","productId":"%s","quantity":5,"unitCost":10,
                         "reasonCode":"OPENING_BALANCE"}""".formatted(place, product))).andReturn();
        return result.getResponse().getStatus();
    }

    private int read(String actor, UUID place) throws Exception {
        return mvc.perform(get("/api/v1/inventory/balances").header(HttpHeaders.AUTHORIZATION, actors.get(actor))
                .param("locationId", place.toString())).andReturn().getResponse().getStatus();
    }

    private record Expect(int adjustOne, int adjustTwo, int adjustStore, int readOne, int readTwo, int readStore) {
    }

    @Test
    @DisplayName("every actor, every place: a role reaches exactly its own scope, an organization role both kinds, nobody another organization")
    void accessMatrix() throws Exception {
        Map<String, Expect> expected = new LinkedHashMap<>();
        expected.put("super admin", new Expect(201, 201, 201, 200, 200, 200));
        expected.put("organization admin", new Expect(201, 201, 201, 200, 200, 200));
        expected.put("manager of shop one", new Expect(201, 404, 404, 200, 404, 404));
        expected.put("storekeeper of the store", new Expect(404, 404, 201, 404, 404, 200));
        expected.put("reader at shop one", new Expect(403, 404, 404, 200, 404, 404));
        expected.put("no roles", new Expect(404, 404, 404, 404, 404, 404));
        expected.put("admin of another organization", new Expect(404, 404, 404, 404, 404, 404));

        Map<String, Expect> actual = new LinkedHashMap<>();
        for (String actor : expected.keySet()) {
            actual.put(actor, new Expect(adjust(actor, shopOne), adjust(actor, shopTwo), adjust(actor, store),
                    read(actor, shopOne), read(actor, shopTwo), read(actor, store)));
        }
        assertThat(actual).isEqualTo(expected);
    }

    @Test
    @DisplayName("a location really holds the stock: balance row, movement and a read of it, at the location's id")
    void locationHoldsStock() throws Exception {
        assertThat(adjust("manager of shop one", shopOne)).isEqualTo(201);

        Map<String, Object> balance = jdbc.queryForMap(
                "SELECT quantity_on_hand, avg_unit_cost FROM inventory.stock_balance WHERE location_id = ? AND product_id = ?",
                shopOne, product);
        assertThat(balance.get("quantity_on_hand").toString()).startsWith("5");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM inventory.stock_movement WHERE location_id = ?", Integer.class, shopOne))
                .isEqualTo(1);
        MvcResult page = mvc.perform(get("/api/v1/inventory/balances").header(HttpHeaders.AUTHORIZATION, actors.get("manager of shop one"))
                .param("locationId", shopOne.toString())).andReturn();
        var item = json.readTree(page.getResponse().getContentAsString()).get("items").get(0);
        assertThat(item.get("locationId").stringValue()).isEqualTo(shopOne.toString());
        // The row names its place so the screen needs no second lookup (core plan 29): current id, code and name.
        assertThat(item.get("location").get("id").stringValue()).isEqualTo(shopOne.toString());
        assertThat(item.get("location").get("name").stringValue()).isEqualTo("Shop One");
        assertThat(item.get("location").get("code").stringValue()).isEqualTo("ONE");

        MvcResult ledger = mvc.perform(get("/api/v1/inventory/movements").header(HttpHeaders.AUTHORIZATION, actors.get("manager of shop one"))
                .param("locationId", shopOne.toString())).andReturn();
        var movement = json.readTree(ledger.getResponse().getContentAsString()).get("items").get(0);
        assertThat(movement.get("location").get("id").stringValue()).isEqualTo(shopOne.toString());
        assertThat(movement.get("location").get("name").stringValue()).isEqualTo("Shop One");
    }

    @Test
    @DisplayName("an archived place, the system transit stock location, and an unknown id all refuse stock — the transit place still reads")
    void unusablePlaces() throws Exception {
        jdbc.update("UPDATE organization.location SET status = 'ARCHIVED' WHERE id = ?", shopTwo);

        assertThat(adjust("super admin", shopTwo)).as("archived location").isEqualTo(409);
        assertThat(adjust("super admin", transit)).as("system transit stockLocation").isEqualTo(409);
        assertThat(adjust("super admin", UUID.randomUUID())).as("unknown id").isEqualTo(404);
        assertThat(read("super admin", transit)).as("what is in transit can be looked at").isEqualTo(200);
        assertThat(adjust("super admin", foreignShop)).as("another organization's location is still a location, but the product is not its own")
                .isEqualTo(409);
    }

    @Test
    @DisplayName("a location's own negative-stock policy applies: refused by default, allowed when the location says so")
    void locationNegativeStockPolicy() throws Exception {
        UUID lenient = TestIdentities.locationOf(jdbc, "STORE", org, "LAX", "Lenient Shop", null, true);
        String out = """
                {"locationId":"%s","productId":"%s","quantity":-3,"unitCost":0,"reasonCode":"WASTAGE"}""";

        for (Object[] row : new Object[][]{{shopOne, 409}, {lenient, 201}}) {
            MvcResult result = mvc.perform(post("/api/v1/inventory/adjustments")
                    .header(HttpHeaders.AUTHORIZATION, actors.get("organization admin"))
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .contentType(MediaType.APPLICATION_JSON).content(out.formatted(row[0], product))).andReturn();
            assertThat(result.getResponse().getStatus()).as(row[0].toString()).isEqualTo(row[1]);
        }
    }
}
