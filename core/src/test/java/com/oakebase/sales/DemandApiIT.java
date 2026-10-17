package com.oakebase.sales;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Core plan 30: tomorrow's want, by place and product, against the shelf. The books are raw SQL - standing orders of
 * every slot kind, orders in every state, stock - so a fixture built by the code under test cannot agree with a bug. The
 * day is Monday 7 January 2030 in {@code Asia/Dhaka} (the organization's default), and the arithmetic is checked to the
 * figure: counted once, in the base unit, committed orders shown but not asked of the shelf again, shortfall per place.
 *
 * <pre>
 *   shop A (run by unit RA)                         shop B (run by unit RB)
 *     MILK  daily 20 L          (c1)                  MILK  daily 7 L (c9)
 *           Monday 2 crates=24 L (c2)
 *           daily 10 L + its DRAFT (c4)  -> drafted
 *           hand-made DRAFT 5 L (c5)     -> drafted
 *           CONFIRMED 40 L, 15 delivered (c6) -> committed 25
 *     GHEE  CONFIRMED 3 kg (c6)          -> committed
 *           + 4 L (c11, its draft was cancelled -> a subscription again); c10's draft is DELIVERED -> nothing
 *     shelf: 100 on hand, 60 reserved -> 40 free     shelf: nothing
 * </pre>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("next-day demand")
class DemandApiIT extends AbstractIntegrationTest {

    private static final String DATE = "2030-01-07";
    private static final String DEMAND = "/api/v1/sales/demand";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    private UUID organization;
    private UUID shopA;
    private UUID shopB;
    private UUID unitA;
    private UUID unitB;
    private UUID litre;
    private UUID kilo;
    private UUID crate;
    private UUID milk;
    private UUID ghee;
    private int orderSeq;

    private String admin;

    @BeforeEach
    void seed() {
        organization = TestIdentities.organization(jdbc, "DM");
        unitA = TestIdentities.orgUnit(jdbc, organization, "RA", null);
        unitB = TestIdentities.orgUnit(jdbc, organization, "RB", null);
        shopA = TestIdentities.location(jdbc, organization, "SA", null, unitA, "STORE", "SELL", "HOLD_STOCK");
        shopB = TestIdentities.location(jdbc, organization, "SB", null, unitB, "STORE", "SELL", "HOLD_STOCK");

        litre = uom("L");
        kilo = uom("KG");
        crate = uom("CR");
        milk = product("MILK", litre);
        ghee = product("GHEE", kilo);
        jdbc.update("INSERT INTO catalog.uom_conversion (product_id, from_uom_id, to_uom_id, factor) VALUES (?, ?, ?, 12)", milk, crate, litre);

        // c1: every day, 20 L.   c2: Mondays, 2 crates (= 24 L).   c3: paused - never due.
        // c4: every day, 10 L - and its draft for the day already exists.   c9: every day at shop B, 7 L.
        template(shopA, "DAILY", null, milk, litre, "20", "ACTIVE");
        template(shopA, "WEEKDAY", 1, milk, crate, "2", "ACTIVE");
        template(shopA, "DAILY", null, milk, litre, "99", "PAUSED");
        UUID c4Template = template(shopA, "DAILY", null, milk, litre, "10", "ACTIVE");
        template(shopB, "DAILY", null, milk, litre, "7", "ACTIVE");
        order(shopA, "DRAFT", "2030-01-06T18:30:00Z", c4Template, DATE, milk, litre, "10", "0");      // the prepared draft of c4

        order(shopA, "DRAFT", "2030-01-07T05:00:00Z", null, null, milk, litre, "5", "0");              // c5, hand-made
        order(shopA, "PARTIALLY_DELIVERED", "2030-01-07T05:00:00Z", null, null, milk, litre, "40", "15");  // c6, 25 still to go
        order(shopA, "CONFIRMED", "2030-01-07T05:00:00Z", null, null, milk, litre, "8", "0");          // committed, nothing delivered
        order(shopA, "CONFIRMED", "2030-01-07T05:00:00Z", null, null, ghee, kilo, "3", "0");
        // A prepared order that is already DELIVERED: its standing order is "prepared" (not a subscription again) and the
        // order itself wants nothing more. A CANCELLED one frees its standing order to count as a subscription again.
        UUID deliveredTemplate = template(shopA, "DAILY", null, milk, litre, "6", "ACTIVE");
        order(shopA, "DELIVERED", "2030-01-06T18:30:00Z", deliveredTemplate, DATE, milk, litre, "6", "6");
        UUID cancelledTemplate = template(shopA, "DAILY", null, milk, litre, "4", "ACTIVE");
        order(shopA, "CANCELLED", "2030-01-06T18:30:00Z", cancelledTemplate, DATE, milk, litre, "4", "0");
        // Prepared for the NEXT day though its business date falls on this one: the scheduled date rules.
        order(shopA, "DRAFT", "2030-01-07T05:00:00Z", null, "2030-01-08", milk, litre, "500", "0");
        // Not that day, not live, or not in a state that wants stock - all ignored.
        order(shopA, "DELIVERED", "2030-01-07T05:00:00Z", null, null, milk, litre, "500", "500");
        order(shopA, "CANCELLED", "2030-01-07T05:00:00Z", null, null, milk, litre, "500", "0");
        order(shopA, "CLOSED", "2030-01-07T05:00:00Z", null, null, milk, litre, "500", "100");
        order(shopA, "DRAFT", "2030-01-08T05:00:00Z", null, null, milk, litre, "500", "0");            // the next day
        order(shopA, "DRAFT", "2030-01-07T18:30:00Z", null, null, milk, litre, "500", "0");            // 8 January 00:30 in Dhaka
        order(shopA, "DRAFT", "2030-01-06T18:30:00Z", null, null, ghee, kilo, "2", "0");               // 7 January 00:30 in Dhaka: counts

        jdbc.update("INSERT INTO inventory.stock_balance (location_id, product_id, quantity_on_hand, quantity_reserved, avg_unit_cost) VALUES (?, ?, 100, 60, 10)",
                shopA, milk);

        admin = bearer(TestIdentities.superAdmin(jdbc));
    }

    private UUID uom(String prefix) {
        return jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, ?) RETURNING id", UUID.class, UniqueCode.of(prefix), prefix);
    }

    private UUID product(String name, UUID baseUom) {
        return jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, ?, ?) RETURNING id",
                UUID.class, organization, UniqueCode.of(name), name, baseUom);
    }

    private UUID customer() {
        return jdbc.queryForObject("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Customer') RETURNING id",
                UUID.class, organization, UniqueCode.of("C"));
    }

    private UUID template(UUID at, String kind, Integer weekday, UUID product, UUID uom, String quantity, String status) {
        UUID id = jdbc.queryForObject("""
                INSERT INTO sales.recurring_order_template (organization_id, location_id, customer_id, starts_on, status)
                VALUES (?, ?, ?, DATE '2029-12-01', ?) RETURNING id
                """, UUID.class, organization, at, customer(), status);
        jdbc.update("""
                INSERT INTO sales.recurring_order_template_slot (template_id, position, kind, weekday, product_id, uom_id, quantity)
                VALUES (?, 0, ?, ?, ?, ?, ?::numeric)
                """, id, kind, weekday, product, uom, quantity);
        return id;
    }

    private void order(UUID at, String status, String occurredAt, UUID templateId, String scheduledFor, UUID product, UUID uom,
                       String ordered, String delivered) {
        UUID id = jdbc.queryForObject("""
                INSERT INTO sales.sales_order (organization_id, location_id, customer_id, source_template_id, scheduled_for,
                                               order_no, status, occurred_at)
                VALUES (?, ?, ?, ?, ?::date, ?, ?, ?::timestamptz) RETURNING id
                """, UUID.class, organization, at, customer(), templateId, scheduledFor, "SO-DM-" + (++orderSeq), status, occurredAt);
        jdbc.update("""
                INSERT INTO sales.sales_order_line (sales_order_id, line_no, product_id, uom_id, ordered_quantity, delivered_quantity, entered_quantity)
                VALUES (?, 1, ?, ?, ?::numeric, ?::numeric, ?::numeric)
                """, id, product, uom, ordered, delivered, ordered);
    }

    private String bearer(UUID account) {
        return "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    private String actor(UUID accountOrg, String scopeType, UUID scopeId, String... permissions) {
        UUID account = TestIdentities.account(jdbc, "dm", accountOrg);
        UUID role = TestIdentities.role(jdbc, "DM", "Planner", accountOrg, permissions);
        TestIdentities.assign(jdbc, account, role, scopeType, scopeId);
        return bearer(account);
    }

    private JsonNode demand(String as, String... extraParams) throws Exception {
        var request = get(DEMAND).header(HttpHeaders.AUTHORIZATION, as)
                .param("organizationId", organization.toString()).param("date", DATE);
        for (int i = 0; i < extraParams.length; i += 2) {
            request.param(extraParams[i], extraParams[i + 1]);
        }
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode row(JsonNode view, UUID location, String productName) {
        for (JsonNode row : view.get("rows")) {
            if (row.get("location").get("id").stringValue().equals(location.toString())
                    && row.get("product").get("name").stringValue().equals(productName)) {
                return row;
            }
        }
        return null;
    }

    private static void assertQuantities(JsonNode row, String subscription, String drafted, String committed, String needsStock,
                                         String available, String shortfall) {
        assertThat(row.get("subscription").asDecimal()).as("subscription").isEqualByComparingTo(subscription);
        assertThat(row.get("drafted").asDecimal()).as("drafted").isEqualByComparingTo(drafted);
        assertThat(row.get("committed").asDecimal()).as("committed").isEqualByComparingTo(committed);
        assertThat(row.get("needsStock").asDecimal()).as("needsStock").isEqualByComparingTo(needsStock);
        assertThat(row.get("available").asDecimal()).as("available").isEqualByComparingTo(available);
        assertThat(row.get("shortfall").asDecimal()).as("shortfall").isEqualByComparingTo(shortfall);
    }

    @Test
    @DisplayName("every source is counted once, in the base unit, in the day of the organization's own timezone; shortfall is per place")
    void theWholeDay() throws Exception {
        JsonNode view = demand(admin);

        // Shop A, milk: standing orders 20 L + 2 crates (24 L) + 4 L (its draft was cancelled), nothing for the paused one, not
        // c4 again (its draft exists) and not c10 (its order is delivered); drafts 10 + 5; part-delivered 40 with 15 gone = 25 and
        // a confirmed 8 still to go = 33; the shelf has 100 - 60 = 40 free.
        JsonNode milkA = row(view, shopA, "MILK");
        assertQuantities(milkA, "48", "15", "33", "63", "40", "23");
        assertThat(milkA.get("baseUom").get("id").stringValue()).isEqualTo(litre.toString());

        // Shop A, ghee: the confirmed 3 kg is still to go (shown), the draft 2 kg dated 00:30 on the 7th in Dhaka counts, the
        // order at 00:30 on the 8th does not. No stock row at all: free is zero.
        assertQuantities(row(view, shopA, "GHEE"), "0", "2", "3", "2", "0", "2");

        // Shop B has a standing order and a bare shelf.
        assertQuantities(row(view, shopB, "MILK"), "7", "0", "0", "7", "0", "7");
        assertThat(view.get("rows")).hasSize(3);

        // Totals sum the places; the shortfall is each place's own, never netted.
        JsonNode totals = view.get("totals");
        assertThat(totals).hasSize(2);
        JsonNode milkTotal = null;
        for (JsonNode total : totals) {
            if (total.get("product").get("name").stringValue().equals("MILK")) {
                milkTotal = total;
            }
        }
        assertThat(milkTotal.get("subscription").asDecimal()).isEqualByComparingTo("55");
        assertThat(milkTotal.get("drafted").asDecimal()).isEqualByComparingTo("15");
        assertThat(milkTotal.get("committed").asDecimal()).isEqualByComparingTo("33");
        assertThat(milkTotal.get("needsStock").asDecimal()).isEqualByComparingTo("70");
        assertThat(milkTotal.get("shortfall").asDecimal()).isEqualByComparingTo("30");

        // Due and not yet prepared: c1, c2, c9, c11 - the paused one is not due, c4 has its draft, c10's order is delivered.
        assertThat(view.get("preparable").get("templateCount").asInt()).isEqualTo(4);
        assertThat(view.get("date").stringValue()).isEqualTo(DATE);
        assertThat(view.get("generatedAt").isNull()).isFalse();
    }

    @Test
    @DisplayName("preparing a draft moves a standing order from subscription to drafted without changing what the shelf must find")
    void preparingMovesTheQuantityNotTheTotal() throws Exception {
        JsonNode before = demand(admin);
        UUID c1 = jdbc.queryForObject("""
                SELECT t.id FROM sales.recurring_order_template t JOIN sales.recurring_order_template_slot s ON s.template_id = t.id
                WHERE t.organization_id = ? AND s.kind = 'DAILY' AND s.quantity = 20 AND t.location_id = ?
                """, UUID.class, organization, shopA);
        order(shopA, "DRAFT", "2030-01-06T18:30:00Z", c1, DATE, milk, litre, "20", "0");

        JsonNode after = demand(admin);
        JsonNode milkA = row(after, shopA, "MILK");
        assertQuantities(milkA, "28", "35", "33", "63", "40", "23");
        assertThat(milkA.get("needsStock").asDecimal()).isEqualByComparingTo(row(before, shopA, "MILK").get("needsStock").asDecimal());
        assertThat(after.get("preparable").get("templateCount").asInt()).isEqualTo(3);
    }

    @Test
    @DisplayName("confirming an order reserves its stock: committed grows, the shelf shrinks, the shortfall does not count it twice")
    void confirmedOrdersAreNotAskedOfTheShelfTwice() throws Exception {
        // The draft of c4 (10 L) is confirmed: it now holds 10 L of the shelf (reserved 60 -> 70) and moves to committed.
        jdbc.update("UPDATE sales.sales_order SET status = 'CONFIRMED' WHERE scheduled_for = DATE '2030-01-07' AND status = 'DRAFT'");
        jdbc.update("UPDATE inventory.stock_balance SET quantity_reserved = 70 WHERE location_id = ? AND product_id = ?", shopA, milk);

        JsonNode milkA = row(demand(admin), shopA, "MILK");
        assertQuantities(milkA, "48", "5", "43", "53", "30", "23");
    }

    @Test
    @DisplayName("a standing order in a unit with no conversion to the base unit is a clear error, not a silent gap")
    void missingConversionIsLoud() throws Exception {
        UUID box = uom("BX");
        template(shopB, "DAILY", null, milk, box, "3", "ACTIVE");
        MvcResult result = mvc.perform(get(DEMAND).header(HttpHeaders.AUTHORIZATION, admin)
                .param("organizationId", organization.toString()).param("date", DATE)).andReturn();
        assertThat(result.getResponse().getStatus()).isGreaterThanOrEqualTo(400);
        assertThat(json.readTree(result.getResponse().getContentAsString()).get("code").stringValue())
                .isEqualTo("PRODUCT.CONVERSION_NOT_DEFINED");
    }

    @Test
    @DisplayName("a date with nothing wanted (before any standing order starts, with no orders) is an empty answer, not an error")
    void nothingWanted() throws Exception {
        MvcResult result = mvc.perform(get(DEMAND).header(HttpHeaders.AUTHORIZATION, admin)
                .param("organizationId", organization.toString()).param("date", "2029-11-01")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode view = json.readTree(result.getResponse().getContentAsString());
        assertThat(view.get("rows")).isEmpty();
        assertThat(view.get("totals")).isEmpty();
    }

    @Test
    @DisplayName("who sees which places: a shop manager only theirs, a regional manager their region, nobody what SALES.READ does not reach; narrowing only removes")
    void reach() throws Exception {
        String shopManagerA = actor(organization, "LOCATION", shopA, "SALES.READ");
        String regionB = actor(organization, "ORG_UNIT", unitB, "SALES.READ");
        String orgReader = actor(organization, "ORGANIZATION", organization, "SALES.READ");
        String noSalesRead = actor(organization, "ORGANIZATION", organization, "INVENTORY.READ", "CUSTOMER.READ");
        UUID otherOrganization = TestIdentities.organization(jdbc, "DX");
        String otherOrgAdmin = actor(otherOrganization, "ORGANIZATION", otherOrganization, "SALES.READ");
        String strangerAtOtherShop = actor(organization, "LOCATION", shopB, "SALES.READ");

        JsonNode a = demand(shopManagerA);
        assertThat(a.get("rows")).hasSize(2);
        assertThat(row(a, shopB, "MILK")).isNull();
        assertThat(a.get("preparable").get("templateCount").asInt()).as("c1, c2 and c11 only").isEqualTo(3);

        JsonNode region = demand(regionB);
        assertThat(region.get("rows")).hasSize(1);
        assertThat(row(region, shopB, "MILK")).isNotNull();
        assertThat(region.get("preparable").get("templateCount").asInt()).isEqualTo(1);

        assertThat(demand(orgReader).get("rows")).hasSize(3);
        assertThat(demand(noSalesRead).get("rows")).as("INVENTORY.READ is not SALES.READ").isEmpty();
        assertThat(demand(noSalesRead).get("preparable").get("templateCount").asInt()).isZero();
        assertThat(demand(otherOrgAdmin).get("rows")).as("another organization sees none of this one").isEmpty();

        // Narrowing: by place, by org unit (the places it runs), both only ever removing.
        assertThat(demand(orgReader, "locationId", shopB.toString()).get("rows")).hasSize(1);
        assertThat(demand(orgReader, "orgUnitId", unitA.toString()).get("rows")).hasSize(2);
        assertThat(demand(shopManagerA, "locationId", shopB.toString()).get("rows"))
                .as("naming a place outside the reach is an empty answer, never an error").isEmpty();
        assertThat(demand(strangerAtOtherShop, "orgUnitId", unitA.toString()).get("rows")).isEmpty();
        assertThat(demand(orgReader, "locationId", shopA.toString(), "orgUnitId", unitB.toString()).get("rows"))
                .as("shop A is not run by unit RB").isEmpty();
    }
}
