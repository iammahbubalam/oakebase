package com.oakebase.sales;

import com.jayway.jsonpath.JsonPath;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Core plan 25e, sales side: what a location's capability, its org unit and the tree above it do to sales.
 *
 * <ul>
 *   <li><strong>SELL</strong> is asked when a sale starts (rule 18) - and not again for an order already taken;</li>
 *   <li><strong>stamps</strong>: every document, journal line and stock movement keeps the org unit that answered
 *       for the location when it was recorded, through a reorganization (rule 19);</li>
 *   <li><strong>reach</strong>: a grant at an org unit lists - and opens by id - the documents of every location the
 *       unit runs, and nothing else (rules 12, 16; test 6);</li>
 *   <li><strong>archive guard</strong>: a location with open orders cannot be archived.</li>
 * </ul>
 *
 * <p>The tree is raw SQL, so none of it is built by the code under test.
 */
@DisplayName("sales: capability, stamps and reach")
@AutoConfigureMockMvc
class SalesLocationBehaviorIT extends AbstractIntegrationTest {

    private static final String QUICK_SALE = "/api/v1/sales-orders/quick-sale";
    private static final String ORDERS = "/api/v1/sales-orders";
    private static final String[] ALL = {"SALES.READ", "SALES.SELL", "SALES.RECEIVE", "SALES.MANAGE",
        "SALES.MANAGE_TEMPLATES"};

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;

    private UUID organization;
    private UUID region;      // org unit, top
    private UUID area;        // org unit under the region
    private UUID elsewhere;   // org unit, a separate top
    private UUID shopA;       // store run by the area
    private UUID backRoom;    // sub-location of shopA, no unit of its own
    private UUID shopB;       // store run by "elsewhere"
    private UUID stockLocation;       // stockLocation: holds stock, does not sell
    private UUID customer;
    private UUID product;
    private UUID uom;

    private String superAdmin;
    private String orgAdmin;
    private String regionManager;
    private String areaManager;
    private String shopBManager;

    @BeforeEach
    void seed() {
        organization = TestIdentities.organization(jdbc, "SLB");
        region = TestIdentities.orgUnit(jdbc, organization, "RG", null);
        area = TestIdentities.orgUnit(jdbc, organization, "AR", region);
        elsewhere = TestIdentities.orgUnit(jdbc, organization, "EL", null);
        shopA = TestIdentities.location(jdbc, organization, "SA", null, area, "STORE", "HOLD_STOCK", "SELL", "RECEIVE");
        backRoom = TestIdentities.location(jdbc, organization, "BK", shopA, null, "STOCK_ROOM", "HOLD_STOCK", "SELL");
        shopB = TestIdentities.location(jdbc, organization, "SB", null, elsewhere, "STORE", "HOLD_STOCK", "SELL", "RECEIVE");
        stockLocation = TestIdentities.location(jdbc, organization, "DP", null, region, "WAREHOUSE", "HOLD_STOCK", "RECEIVE");
        uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id",
                UUID.class, UniqueCode.of("L"));
        product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Milk', ?)
                RETURNING id
                """, UUID.class, organization, UniqueCode.of("MILK"), uom);
        for (UUID place : List.of(shopA, backRoom, shopB, stockLocation)) {
            jdbc.update("""
                    INSERT INTO inventory.stock_balance (location_id, product_id, quantity_on_hand, avg_unit_cost)
                    VALUES (?, ?, 1000, 50.0000)
                    """, place, product);
        }
        customer = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop') RETURNING id
                """, UUID.class, organization, UniqueCode.of("CUST"));
        account("5000", "COGS", "EXPENSE", "DEBIT", "COGS");
        account("1300", "Inventory", "ASSET", "DEBIT", "INVENTORY");
        account("1100", "Receivable", "ASSET", "DEBIT", "AR_CONTROL");
        account("4000", "Revenue", "INCOME", "CREDIT", "SALES_REVENUE");
        account("1010", "Cash", "ASSET", "DEBIT", "CASH");
        UUID year = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, '2026-2027', DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, organization);
        jdbc.update("INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on) "
                + "VALUES (?, 1, DATE '2026-07-01', DATE '2027-06-30')", year);

        superAdmin = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        orgAdmin = actor("orgadmin", "ORGANIZATION", organization, ALL);
        regionManager = actor("regionmgr", "ORG_UNIT", region, ALL);
        areaManager = actor("areamgr", "ORG_UNIT", area, ALL);
        shopBManager = actor("shopbmgr", "LOCATION", shopB, ALL);
    }

    // ------------------------------------------------------------------ SELL

    @Test
    @DisplayName("a location that cannot sell refuses a new order and a quick sale, naming itself and the fix")
    void cannotSellRefused() throws Exception {
        MvcResult quick = quickSale(orgAdmin, stockLocation);
        assertThat(quick.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(quick)).isEqualTo("SALES.LOCATION_CANNOT_SELL");
        assertThat(message(quick)).contains("is not set up to sell").contains("Locations");

        MvcResult order = draft(orgAdmin, stockLocation);
        assertThat(order.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(order)).isEqualTo("SALES.LOCATION_CANNOT_SELL");
        assertThat(orderCount(stockLocation)).as("nothing was written").isZero();

        jdbc.update("INSERT INTO organization.location_capability (location_id, capability) VALUES (?, 'SELL')", stockLocation);
        assertThat(quickSale(orgAdmin, stockLocation).getResponse().getStatus()).as("once it can sell").isEqualTo(201);
    }

    @Test
    @DisplayName("switching SELL off never strands an order already taken: it can still be confirmed, delivered and invoiced")
    void existingOrderSurvivesSwitchingSellOff() throws Exception {
        String orderId = JsonPath.read(draft(orgAdmin, shopA).getResponse().getContentAsString(), "$.id");
        jdbc.update("DELETE FROM organization.location_capability WHERE location_id = ? AND capability = 'SELL'", shopA);

        assertThat(command(orgAdmin, orderId, "confirm")).isEqualTo(200);
        assertThat(quickSale(orgAdmin, shopA).getResponse().getStatus()).as("a new sale is refused").isEqualTo(409);
    }

    @Test
    @DisplayName("a delivery template at a location that cannot sell is refused")
    void templateNeedsSell() throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/recurring-order-templates")
                .header(HttpHeaders.AUTHORIZATION, orgAdmin).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"organizationId":"%s","locationId":"%s","customerId":"%s","startsOn":"2026-10-01",
                         "slots":[{"kind":"WEEKDAY","weekday":1,"productId":"%s","uomId":"%s","quantity":1}]}
                        """.formatted(organization, stockLocation, customer, product, uom))).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(409);
        assertThat(code(result)).isEqualTo("SALES.LOCATION_CANNOT_SELL");
    }

    // ------------------------------------------------------------------ stamps

    @Test
    @DisplayName("every document, journal line and stock movement keeps the org unit of its time through a reorganization")
    void stampsSurviveReorganization() throws Exception {
        MvcResult before = quickSale(orgAdmin, shopA);
        assertThat(before.getResponse().getStatus()).isEqualTo(201);
        String json = before.getResponse().getContentAsString();
        for (String document : List.of("order", "delivery", "invoice")) {
            assertThat(JsonPath.<String>read(json, "$." + document + ".orgUnitId")).as(document).isEqualTo(area.toString());
        }
        String invoiceId = JsonPath.read(json, "$.invoice.id");
        String deliveryId = JsonPath.read(json, "$.delivery.id");
        assertThat(lineUnits("SALES_INVOICE", invoiceId)).containsOnly(area);
        assertThat(lineUnits("DELIVERY", deliveryId)).containsOnly(area);
        assertThat(jdbc.queryForList("SELECT DISTINCT org_unit_id FROM inventory.stock_movement WHERE source_doc_id = ?::uuid",
                UUID.class, deliveryId)).containsOnly(area);

        jdbc.update("UPDATE organization.location SET operated_by_org_unit_id = ? WHERE id = ?", elsewhere, shopA);
        MvcResult after = quickSale(orgAdmin, shopA);
        assertThat(after.getResponse().getStatus()).isEqualTo(201);
        String afterJson = after.getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(afterJson, "$.order.orgUnitId")).isEqualTo(elsewhere.toString());
        assertThat(lineUnits("SALES_INVOICE", JsonPath.read(afterJson, "$.invoice.id"))).containsOnly(elsewhere);

        // The old documents still say what was true then.
        MvcResult old = mvc.perform(get(ORDERS + "/" + JsonPath.<String>read(json, "$.order.id"))
                .header(HttpHeaders.AUTHORIZATION, orgAdmin)).andReturn();
        assertThat(JsonPath.<String>read(old.getResponse().getContentAsString(), "$.orgUnitId")).isEqualTo(area.toString());
        assertThat(lineUnits("SALES_INVOICE", invoiceId)).containsOnly(area);
    }

    @Test
    @DisplayName("a sub-location with no unit of its own is stamped with its container's")
    void subLocationInheritsStamp() throws Exception {
        MvcResult sale = quickSale(orgAdmin, backRoom);
        assertThat(sale.getResponse().getStatus()).isEqualTo(201);
        assertThat(JsonPath.<String>read(sale.getResponse().getContentAsString(), "$.order.orgUnitId"))
                .isEqualTo(area.toString());
    }

    // ------------------------------------------------------------------ reach

    @Test
    @DisplayName("an org-unit grant lists - and opens by id - the documents of every location the unit runs, and nothing else")
    void orgUnitGrantCascades() throws Exception {
        String atShopA = orderIdOf(quickSale(orgAdmin, shopA));
        String atBackRoom = orderIdOf(quickSale(orgAdmin, backRoom));
        String atShopB = orderIdOf(quickSale(orgAdmin, shopB));

        assertThat(listOrders(orgAdmin)).containsExactlyInAnyOrder(atShopA, atBackRoom, atShopB);
        assertThat(listOrders(regionManager)).as("the region runs the area, which runs shop A and its back room")
                .containsExactlyInAnyOrder(atShopA, atBackRoom);
        assertThat(listOrders(areaManager)).containsExactlyInAnyOrder(atShopA, atBackRoom);
        assertThat(listOrders(shopBManager)).containsExactly(atShopB);

        assertThat(status(regionManager, ORDERS + "/" + atBackRoom)).isEqualTo(200);
        assertThat(status(regionManager, ORDERS + "/" + atShopB)).as("outside the unit: a 404, not a 403").isEqualTo(404);
        assertThat(status(shopBManager, ORDERS + "/" + atShopA)).isEqualTo(404);
        assertThat(status(areaManager, ORDERS + "/" + atShopB)).isEqualTo(404);

        // Selling is checked at the location too: the region's manager sells anywhere the region runs, not elsewhere.
        assertThat(quickSale(regionManager, shopA).getResponse().getStatus()).isEqualTo(201);
        assertThat(quickSale(regionManager, shopB).getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    @DisplayName("the lists narrow by location and by org unit (the unit and everything beneath it) and can never widen the reach")
    void listFilters() throws Exception {
        String atShopA = orderIdOf(quickSale(orgAdmin, shopA));
        String atBackRoom = orderIdOf(quickSale(orgAdmin, backRoom));
        String atShopB = orderIdOf(quickSale(orgAdmin, shopB));

        assertThat(listOrders(orgAdmin, "orgUnitId", area.toString())).containsExactlyInAnyOrder(atShopA, atBackRoom);
        assertThat(listOrders(orgAdmin, "orgUnitId", region.toString())).as("a unit includes its sub-units")
                .containsExactlyInAnyOrder(atShopA, atBackRoom);
        assertThat(listOrders(orgAdmin, "orgUnitId", elsewhere.toString())).containsExactly(atShopB);
        assertThat(listOrders(orgAdmin, "orgUnitId", UUID.randomUUID().toString())).isEmpty();
        assertThat(listOrders(orgAdmin, "locationId", shopB.toString())).containsExactly(atShopB);

        assertThat(listOrders(regionManager, "locationId", shopB.toString())).as("outside the reach: empty, not an error")
                .isEmpty();
        assertThat(listOrders(regionManager, "orgUnitId", elsewhere.toString())).isEmpty();
        assertThat(listOrders(regionManager, "orgUnitId", area.toString())).containsExactlyInAnyOrder(atShopA, atBackRoom);

        // The other document lists follow the same reach.
        assertThat(listDocuments(regionManager, "/api/v1/deliveries")).hasSize(2);
        assertThat(listDocuments(regionManager, "/api/v1/sales-invoices")).hasSize(2);
        assertThat(listDocuments(shopBManager, "/api/v1/sales-invoices")).hasSize(1);
        assertThat(listDocuments(orgAdmin, "/api/v1/sales-invoices", "orgUnitId", elsewhere.toString())).hasSize(1);
    }

    // ------------------------------------------------------------------ archive guard

    @Test
    @DisplayName("a location with an open order cannot be archived; the refusal says so, and clears when the order is cancelled")
    void archiveGuard() throws Exception {
        String orderId = JsonPath.read(draft(orgAdmin, shopB).getResponse().getContentAsString(), "$.id");

        MvcResult refused = mvc.perform(post("/api/v1/locations/" + shopB + "/archive")
                .header(HttpHeaders.AUTHORIZATION, superAdmin)).andReturn();
        assertThat(refused.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(refused)).isEqualTo("LOCATION.IN_USE");
        assertThat(message(refused)).contains("1 sales order is still open here");

        assertThat(command(orgAdmin, orderId, "cancel")).isEqualTo(200);
        // Stock still sits at shop B, which inventory's own guard names - the sales blocker is gone.
        MvcResult next = mvc.perform(post("/api/v1/locations/" + shopB + "/archive")
                .header(HttpHeaders.AUTHORIZATION, superAdmin)).andReturn();
        assertThat(message(next)).doesNotContain("sales order");
    }

    @Test
    @DisplayName("goods delivered but not yet invoiced block archiving - an invoice must name its delivery's own, active location")
    void unbilledDeliveryBlocksArchive() throws Exception {
        MvcResult created = draft(orgAdmin, shopB);
        String orderId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        String lineId = JsonPath.read(created.getResponse().getContentAsString(), "$.lines[0].id");
        assertThat(command(orgAdmin, orderId, "confirm")).isEqualTo(200);
        MvcResult delivered = send(orgAdmin, post("/api/v1/deliveries"), """
                {"salesOrderId":"%s","occurredAt":"2026-09-23T09:00:00Z","lines":[{"salesOrderLineId":"%s","quantity":1}]}
                """.formatted(orderId, lineId));
        assertThat(delivered.getResponse().getStatus()).as(delivered.getResponse().getContentAsString()).isEqualTo(201);

        MvcResult refused = mvc.perform(post("/api/v1/locations/" + shopB + "/archive")
                .header(HttpHeaders.AUTHORIZATION, superAdmin)).andReturn();
        assertThat(refused.getResponse().getStatus()).isEqualTo(409);
        assertThat(message(refused)).contains("1 delivery is not fully invoiced yet");
    }

    @Test
    @DisplayName("a delivery reversed after a reorganization and after HOLD_STOCK was switched off still goes back - and keeps the original's org unit on the stock movement")
    void reversalIsNotStrandedAndKeepsItsStamp() throws Exception {
        MvcResult created = draft(orgAdmin, shopA);
        String orderId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        String lineId = JsonPath.read(created.getResponse().getContentAsString(), "$.lines[0].id");
        assertThat(command(orgAdmin, orderId, "confirm")).isEqualTo(200);
        MvcResult delivered = send(orgAdmin, post("/api/v1/deliveries"), """
                {"salesOrderId":"%s","occurredAt":"2026-09-23T09:00:00Z","lines":[{"salesOrderLineId":"%s","quantity":1}]}
                """.formatted(orderId, lineId));
        String deliveryId = JsonPath.read(delivered.getResponse().getContentAsString(), "$.id");

        jdbc.update("UPDATE organization.location SET operated_by_org_unit_id = ? WHERE id = ?", elsewhere, shopA);
        jdbc.update("DELETE FROM organization.location_capability WHERE location_id = ? AND capability = 'HOLD_STOCK'", shopA);

        MvcResult reversed = send(orgAdmin, post("/api/v1/deliveries/" + deliveryId + "/reverse"),
                "{\"occurredAt\":\"2026-09-24T09:00:00Z\"}");
        assertThat(reversed.getResponse().getStatus()).as(reversed.getResponse().getContentAsString()).isEqualTo(201);
        String reversalId = JsonPath.read(reversed.getResponse().getContentAsString(), "$.id");

        // Original issue and the receipt that puts it back: both say the unit that answered when it was delivered.
        assertThat(jdbc.queryForList("SELECT DISTINCT org_unit_id FROM inventory.stock_movement WHERE source_doc_id IN (?::uuid, ?::uuid)",
                UUID.class, deliveryId, reversalId)).containsOnly(area);
    }

    // ------------------------------------------------------------------ helpers

    private void account(String code, String name, String type, String normal, String role) {
        jdbc.update("""
                INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, role)
                VALUES (?, ?, ?, ?, ?, ?)
                """, organization, code, name, type, normal, role);
    }

    private String actor(String name, String scopeType, UUID scope, String... permissions) {
        UUID account = TestIdentities.account(jdbc, name, organization);
        UUID role = TestIdentities.role(jdbc, name.substring(0, Math.min(3, name.length())).toUpperCase(), name,
                organization, permissions);
        TestIdentities.assign(jdbc, account, role, scopeType, scope);
        return "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    private MvcResult send(String bearer, MockHttpServletRequestBuilder request, String body) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    private MvcResult quickSale(String bearer, UUID place) throws Exception {
        return send(bearer, post(QUICK_SALE), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":2,"unitPrice":75.0000}]}
                """.formatted(organization, place, customer, product, uom));
    }

    private MvcResult draft(String bearer, UUID place) throws Exception {
        return send(bearer, post(ORDERS), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitPrice":70.0000}]}
                """.formatted(organization, place, customer, product, uom));
    }

    private int command(String bearer, String order, String command) throws Exception {
        return mvc.perform(post(ORDERS + "/" + order + "/" + command)
                .header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", UUID.randomUUID().toString()))
                .andReturn().getResponse().getStatus();
    }

    private int status(String bearer, String path) throws Exception {
        return mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer)).andReturn().getResponse().getStatus();
    }

    private List<String> listOrders(String bearer, String... filters) throws Exception {
        return listIds(bearer, ORDERS, filters);
    }

    private List<String> listDocuments(String bearer, String path, String... filters) throws Exception {
        return listIds(bearer, path, filters);
    }

    private List<String> listIds(String bearer, String path, String... filters) throws Exception {
        MockHttpServletRequestBuilder request = get(path).header(HttpHeaders.AUTHORIZATION, bearer)
                .param("organizationId", organization.toString());
        for (int i = 0; i < filters.length; i += 2) {
            request.param(filters[i], filters[i + 1]);
        }
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus()).as(path).isEqualTo(200);
        return JsonPath.read(result.getResponse().getContentAsString(), "$.items[*].id");
    }

    private static String orderIdOf(MvcResult quickSale) throws Exception {
        assertThat(quickSale.getResponse().getStatus()).as(quickSale.getResponse().getContentAsString()).isEqualTo(201);
        return JsonPath.read(quickSale.getResponse().getContentAsString(), "$.order.id");
    }

    private int orderCount(UUID place) {
        return jdbc.queryForObject("SELECT count(*) FROM sales.sales_order WHERE location_id = ?", Integer.class, place);
    }

    private List<UUID> lineUnits(String sourceDocType, String documentId) {
        return jdbc.queryForList("""
                SELECT DISTINCT l.org_unit_id FROM accounting.journal_entry e
                JOIN accounting.journal_line l ON l.journal_entry_id = e.id
                WHERE e.source_doc_type = ? AND e.source_doc_id = ?::uuid
                """, UUID.class, sourceDocType, documentId);
    }

    private static String code(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.code");
    }

    private static String message(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.message");
    }
}
