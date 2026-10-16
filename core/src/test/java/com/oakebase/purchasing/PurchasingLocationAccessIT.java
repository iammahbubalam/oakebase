package com.oakebase.purchasing;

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

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Core plan 23e: goods go into a stock location <em>or</em> straight into a shop, and who may receive them
 * follows the receiving place — a storekeeper holds {@code RECEIVE} at one stock location, a shop manager at
 * one location, an organization admin at both. A place the caller cannot see is a 404 identical to an
 * unknown id (rule 16); one they can see but may not act at is a 403 (rule 12). Buying belongs to the
 * organization — no purchasing document names a location — and a posting made where goods land in a shop
 * is tagged with that shop.
 */
@DisplayName("purchasing: who may receive where")
@AutoConfigureMockMvc
class PurchasingLocationAccessIT extends AbstractIntegrationTest {

    private static final String GRN = "/api/v1/goods-receipts";
    private static final String DIRECT = "/api/v1/direct-purchases";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;

    private UUID organization;
    private UUID locationA;
    private UUID locationB;
    private UUID stockLocation;
    private UUID otherStockLocation;
    private UUID supplier;
    private UUID product;
    private UUID uom;
    private UUID orderId;
    private UUID orderLineId;

    private String superAdmin;
    private String orgAdmin;
    private String keeper;
    private String managerA;
    private String managerB;
    private String readerA;
    private String noRoles;
    private String otherOrganizationAdmin;

    @BeforeEach
    void seed() throws Exception {
        organization = TestIdentities.organization(jdbc, "PSA");
        TestIdentities.transitLocation(jdbc, organization);
        locationA = TestIdentities.locationOf(jdbc, "STORE", organization, UniqueCode.of("BR"), "Shop A", null, false);
        locationB = TestIdentities.locationOf(jdbc, "STORE", organization, UniqueCode.of("BR"), "Shop B", null, false);
        stockLocation = TestIdentities.locationOf(jdbc, "WAREHOUSE", organization, UniqueCode.of("WH"), "Central", null, false);
        otherStockLocation = TestIdentities.locationOf(jdbc, "WAREHOUSE", organization, UniqueCode.of("WH"), "Cold", null, false);
        uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id", UUID.class, UniqueCode.of("L"));
        product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, organization, UniqueCode.of("MILK"), uom);
        supplier = insert("INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, 'Farm')", UniqueCode.of("SUP"));
        account("1300", "Inventory", "ASSET", "DEBIT", "INVENTORY");
        account("2100", "GRNI", "LIABILITY", "CREDIT", "GRNI");
        account("2000", "Payables", "LIABILITY", "CREDIT", "AP_CONTROL");
        UUID year = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, '2026-2027', DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, organization);
        jdbc.update("INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on) VALUES (?, 1, DATE '2026-07-01', DATE '2027-06-30')", year);

        String[] all = {"PURCHASING.READ", "PURCHASING.MANAGE", "PURCHASING.APPROVE", "PURCHASING.RECEIVE",
                "PURCHASING.DIRECT_PURCHASE", "PURCHASING.INVOICE", "PURCHASING.PAY"};
        superAdmin = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        orgAdmin = actor("orgadmin", "ORGANIZATION", organization, all);
        keeper = actor("keeper", "LOCATION", stockLocation, "PURCHASING.READ", "PURCHASING.RECEIVE", "PURCHASING.DIRECT_PURCHASE");
        managerA = actor("managera", "LOCATION", locationA, "PURCHASING.READ", "PURCHASING.RECEIVE", "PURCHASING.DIRECT_PURCHASE");
        managerB = actor("managerb", "LOCATION", locationB, "PURCHASING.READ", "PURCHASING.RECEIVE", "PURCHASING.DIRECT_PURCHASE");
        readerA = actor("readera", "LOCATION", locationA, "PURCHASING.READ");
        noRoles = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.account(jdbc, "nobody", organization));
        UUID other = TestIdentities.organization(jdbc, "OTH");
        UUID otherAccount = TestIdentities.account(jdbc, "otheradmin", other);
        TestIdentities.assign(jdbc, otherAccount, TestIdentities.role(jdbc, "OAD", "Other admin", other, all),
                "ORGANIZATION", other);
        otherOrganizationAdmin = "Bearer " + tokens.issue(PrincipalType.STAFF, otherAccount);

        // A purchase order names no location and no place: buying is the organization's.
        MvcResult created = send(orgAdmin, post("/api/v1/purchase-orders"), """
                {"organizationId":"%s","supplierId":"%s","occurredAt":"2026-09-20T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1000,"unitCost":50.0000}]}
                """.formatted(organization, supplier, product, uom));
        assertThat(created.getResponse().getStatus()).as(created.getResponse().getContentAsString()).isEqualTo(201);
        orderId = UUID.fromString(JsonPath.read(created.getResponse().getContentAsString(), "$.id"));
        orderLineId = UUID.fromString(JsonPath.read(created.getResponse().getContentAsString(), "$.lines[0].id"));
        assertThat(mvc.perform(post("/api/v1/purchase-orders/" + orderId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, orgAdmin).header("Idempotency-Key", UUID.randomUUID().toString()))
                .andReturn().getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("receiving against an order: org admin and super admin anywhere; a storekeeper at their stock location; "
            + "a shop manager at their shop — and each is a stranger (404) at the others")
    void whoMayReceiveWhere() throws Exception {
        assertThat(receive(superAdmin, stockLocation)).isEqualTo(201);
        assertThat(receive(orgAdmin, otherStockLocation)).isEqualTo(201);
        assertThat(receive(orgAdmin, locationB)).as("an organization grant covers a location").isEqualTo(201);
        assertThat(receive(keeper, stockLocation)).isEqualTo(201);
        assertThat(receive(managerA, locationA)).as("goods straight into a shop").isEqualTo(201);

        assertThat(receive(keeper, otherStockLocation)).as("a stockLocation grant is one stockLocation").isEqualTo(404);
        assertThat(receive(keeper, locationA)).as("a stockLocation grant is not a location grant").isEqualTo(404);
        assertThat(receive(managerA, stockLocation)).isEqualTo(404);
        assertThat(receive(managerB, locationA)).isEqualTo(404);
        assertThat(receive(noRoles, stockLocation)).isEqualTo(404);
        assertThat(receive(otherOrganizationAdmin, stockLocation)).as("another organization's order").isEqualTo(404);
        assertThat(receive(readerA, locationA)).as("read, but not receive").isEqualTo(403);
    }

    @Test
    @DisplayName("a receipt is stocked where it landed and its ledger entry is tagged with that location, shop or stock location")
    void receiptCarriesItsPlace() throws Exception {
        MvcResult intoShop = receiveResult(managerA, locationA);
        assertThat(JsonPath.<String>read(intoShop.getResponse().getContentAsString(), "$.location.id")).isEqualTo(locationA.toString());
        assertThat(entryLocation("GRN", JsonPath.read(intoShop.getResponse().getContentAsString(), "$.id"))).isEqualTo(locationA);
        assertThat(onHand(locationA)).isEqualByComparingTo("1");

        MvcResult intoStockLocation = receiveResult(keeper, stockLocation);
        assertThat(JsonPath.<String>read(intoStockLocation.getResponse().getContentAsString(), "$.location.id")).isEqualTo(stockLocation.toString());
        assertThat(entryLocation("GRN", JsonPath.read(intoStockLocation.getResponse().getContentAsString(), "$.id"))).isEqualTo(stockLocation);
        assertThat(onHand(stockLocation)).isEqualByComparingTo("1");
    }

    @Test
    @DisplayName("the in-transit place and an archived place are not somewhere goods can be received")
    void notEveryPlaceReceives() throws Exception {
        UUID transit = jdbc.queryForObject("SELECT id FROM organization.location WHERE organization_id = ? AND usage = 'TRANSIT'", UUID.class, organization);
        MvcResult toTransit = receiveResult(superAdmin, transit);
        assertThat(toTransit.getResponse().getStatus()).isEqualTo(409);
        assertThat(JsonPath.<String>read(toTransit.getResponse().getContentAsString(), "$.code")).isEqualTo("PURCHASING.LOCATION_INACTIVE");

        jdbc.update("UPDATE organization.location SET status = 'ARCHIVED' WHERE id = ?", otherStockLocation);
        assertThat(receive(superAdmin, otherStockLocation)).isEqualTo(409);

        // A caller who can see everything still cannot receive an order's goods into another company's place.
        UUID foreign = TestIdentities.locationOf(jdbc, "WAREHOUSE", TestIdentities.organization(jdbc, "FOR"),
                UniqueCode.of("WH"), "Elsewhere", null, false);
        assertThat(receive(superAdmin, foreign)).isEqualTo(409);
        assertThat(direct(superAdmin, foreign)).isEqualTo(409);
    }

    @Test
    @DisplayName("direct purchases follow the same locations; each ledger entry is tagged with the location it was made at")
    void directPurchasesFollowThePlace() throws Exception {
        assertThat(direct(superAdmin, stockLocation)).isEqualTo(201);
        assertThat(direct(keeper, stockLocation)).isEqualTo(201);
        assertThat(direct(managerA, locationA)).isEqualTo(201);
        assertThat(direct(managerB, locationA)).isEqualTo(404);
        assertThat(direct(keeper, locationA)).isEqualTo(404);
        assertThat(direct(readerA, locationA)).isEqualTo(403);
        assertThat(direct(otherOrganizationAdmin, stockLocation)).as("a place of another organization").isEqualTo(404);

        MvcResult inShop = directResult(managerA, locationA);
        assertThat(entryLocation("DIRECT_PURCHASE", JsonPath.read(inShop.getResponse().getContentAsString(), "$.id"))).isEqualTo(locationA);
        MvcResult inStockLocation = directResult(keeper, stockLocation);
        assertThat(entryLocation("DIRECT_PURCHASE", JsonPath.read(inStockLocation.getResponse().getContentAsString(), "$.id"))).isEqualTo(stockLocation);
    }

    @Test
    @DisplayName("reading: a receipt is visible where it was received and a 404 elsewhere; lists follow the named place")
    void readsFollowThePlace() throws Exception {
        String inStockLocation = JsonPath.read(receiveResult(keeper, stockLocation).getResponse().getContentAsString(), "$.id");
        String inShop = JsonPath.read(receiveResult(managerA, locationA).getResponse().getContentAsString(), "$.id");

        assertThat(status(keeper, GRN + "/" + inStockLocation)).isEqualTo(200);
        assertThat(status(keeper, GRN + "/" + inShop)).isEqualTo(404);
        assertThat(status(managerA, GRN + "/" + inShop)).isEqualTo(200);
        assertThat(status(readerA, GRN + "/" + inShop)).isEqualTo(200);
        assertThat(status(managerA, GRN + "/" + inStockLocation)).isEqualTo(404);
        assertThat(status(managerB, GRN + "/" + inShop)).isEqualTo(404);
        assertThat(status(noRoles, GRN + "/" + inShop)).isEqualTo(404);
        assertThat(status(otherOrganizationAdmin, GRN + "/" + inShop)).isEqualTo(404);
        String hidden = body(keeper, GRN + "/" + inShop);
        String unknown = body(keeper, GRN + "/" + UUID.randomUUID());
        assertThat(JsonPath.<String>read(hidden, "$.code")).isEqualTo(JsonPath.read(unknown, "$.code"));

        assertThat(ids(orgAdmin, GRN, null)).containsExactlyInAnyOrder(inStockLocation, inShop);
        assertThat(ids(keeper, GRN, stockLocation)).containsExactly(inStockLocation);
        assertThat(ids(keeper, GRN, locationA)).isEmpty();
        assertThat(ids(keeper, GRN, null)).as("no place named lists what the grant reaches").containsExactly(inStockLocation);
        assertThat(ids(managerA, GRN, locationA)).containsExactly(inShop);
        assertThat(ids(managerB, GRN, locationA)).isEmpty();
        assertThat(ids(noRoles, GRN, locationA)).isEmpty();
    }

    @Test
    @DisplayName("reversing a receipt needs RECEIVE at the place it went to")
    void reverseFollowsThePlace() throws Exception {
        String inShop = JsonPath.read(receiveResult(managerA, locationA).getResponse().getContentAsString(), "$.id");
        assertThat(reverse(readerA, inShop)).as("read only").isEqualTo(403);
        assertThat(reverse(managerB, inShop)).as("another shop's manager").isEqualTo(404);
        assertThat(reverse(keeper, inShop)).isEqualTo(404);
        assertThat(reverse(managerA, inShop)).isEqualTo(201);
        assertThat(onHand(locationA)).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("purchase orders are readable by anyone who may read any place of the organization — and by no one else")
    void purchaseOrderVisibility() throws Exception {
        String path = "/api/v1/purchase-orders/" + orderId;
        assertThat(status(orgAdmin, path)).isEqualTo(200);
        assertThat(status(keeper, path)).as("the storekeeper opens it to receive against it").isEqualTo(200);
        assertThat(status(managerA, path)).as("so does a shop manager").isEqualTo(200);
        assertThat(status(noRoles, path)).isEqualTo(404);
        assertThat(status(otherOrganizationAdmin, path)).isEqualTo(404);
    }

    // ---------------------------------------------------------------- helpers

    private UUID insert(String sql, Object... trailing) {
        Object[] args = new Object[trailing.length + 1];
        args[0] = organization;
        System.arraycopy(trailing, 0, args, 1, trailing.length);
        return jdbc.queryForObject(sql + " RETURNING id", UUID.class, args);
    }

    private void account(String code, String name, String type, String normal, String role) {
        jdbc.update("""
                INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, role)
                VALUES (?, ?, ?, ?, ?, ?)
                """, organization, code, name, type, normal, role);
    }

    private String actor(String name, String scopeType, UUID scope, String... permissions) {
        UUID account = TestIdentities.account(jdbc, name, organization);
        UUID role = TestIdentities.role(jdbc, name.substring(0, 3).toUpperCase(), name, organization, permissions);
        TestIdentities.assign(jdbc, account, role, scopeType, scope);
        return "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    private MvcResult send(String bearer, MockHttpServletRequestBuilder request, String body) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    private MvcResult receiveResult(String bearer, UUID place) throws Exception {
        return send(bearer, post(GRN), """
                {"purchaseOrderId":"%s","locationId":"%s","occurredAt":"2026-09-21T09:00:00Z",
                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":1,"unitCost":50.0000}]}
                """.formatted(orderId, place, orderLineId, uom));
    }

    private int receive(String bearer, UUID place) throws Exception {
        return receiveResult(bearer, place).getResponse().getStatus();
    }

    private MvcResult directResult(String bearer, UUID place) throws Exception {
        return send(bearer, post(DIRECT), """
                {"organizationId":"%s","locationId":"%s","supplierId":"%s","occurredAt":"2026-09-21T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitCost":40.0000}]}
                """.formatted(organization, place, supplier, product, uom));
    }

    private int direct(String bearer, UUID place) throws Exception {
        return directResult(bearer, place).getResponse().getStatus();
    }

    /**
     * The location a document's ledger lines were tagged with (core plan 25: the tag is on every line, and a
     * document's lines all carry the same one); null when they carry none.
     */
    private UUID entryLocation(String sourceDocType, String documentId) {
        return jdbc.queryForObject("""
                SELECT max(l.location_id::text)::uuid FROM accounting.journal_entry e
                JOIN accounting.journal_line l ON l.journal_entry_id = e.id
                WHERE e.source_doc_type = ? AND e.source_doc_id = ?::uuid AND e.reversal_of_id IS NULL
                HAVING count(DISTINCT l.location_id) <= 1
                """, UUID.class, sourceDocType, documentId);
    }

    private int reverse(String bearer, String receiptId) throws Exception {
        return send(bearer, post(GRN + "/" + receiptId + "/reverse"), "{\"occurredAt\":\"2026-09-22T09:00:00Z\"}")
                .getResponse().getStatus();
    }

    private BigDecimal onHand(UUID place) {
        return jdbc.queryForObject("""
                SELECT coalesce(sum(quantity_on_hand), 0) FROM inventory.stock_balance WHERE location_id = ? AND product_id = ?
                """, BigDecimal.class, place, product);
    }

    private int status(String bearer, String path) throws Exception {
        return mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer)).andReturn().getResponse().getStatus();
    }

    private String body(String bearer, String path) throws Exception {
        return mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer)).andReturn().getResponse().getContentAsString();
    }

    private List<String> ids(String bearer, String path, UUID place) throws Exception {
        var request = get(path).header(HttpHeaders.AUTHORIZATION, bearer).param("organizationId", organization.toString());
        if (place != null) {
            request.param("locationId", place.toString());
        }
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return JsonPath.read(result.getResponse().getContentAsString(), "$.items[*].id");
    }
}
