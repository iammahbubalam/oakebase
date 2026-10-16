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

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Core plan 25e, purchasing side: RECEIVE is asked when goods arrive (rule 18) and not when an existing receipt
 * is reversed; receiving documents keep the org unit of their time through a reorganization (rule 19); and a grant
 * at an org unit lists - and opens by id - the receipts of every location the unit runs, and nothing else.
 */
@DisplayName("purchasing: capability, stamps and reach")
@AutoConfigureMockMvc
class PurchasingLocationBehaviorIT extends AbstractIntegrationTest {

    private static final String GRN = "/api/v1/goods-receipts";
    private static final String DIRECT = "/api/v1/direct-purchases";
    private static final String[] ALL = {"PURCHASING.READ", "PURCHASING.MANAGE", "PURCHASING.APPROVE",
            "PURCHASING.RECEIVE", "PURCHASING.DIRECT_PURCHASE", "PURCHASING.INVOICE", "PURCHASING.PAY"};

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;

    private UUID organization;
    private UUID region;
    private UUID area;
    private UUID elsewhere;
    private UUID stockLocationA;       // under the area
    private UUID stockLocationB;       // under "elsewhere"
    private UUID packaging;    // holds stock, does not receive
    private UUID supplier;
    private UUID product;
    private UUID uom;
    private UUID orderId;
    private UUID orderLineId;

    private String orgAdmin;
    private String regionManager;
    private String stockLocationBManager;

    @BeforeEach
    void seed() throws Exception {
        organization = TestIdentities.organization(jdbc, "PLB");
        TestIdentities.transitLocation(jdbc, organization);
        region = TestIdentities.orgUnit(jdbc, organization, "RG", null);
        area = TestIdentities.orgUnit(jdbc, organization, "AR", region);
        elsewhere = TestIdentities.orgUnit(jdbc, organization, "EL", null);
        stockLocationA = TestIdentities.location(jdbc, organization, "DA", null, area, "WAREHOUSE", "HOLD_STOCK", "RECEIVE");
        stockLocationB = TestIdentities.location(jdbc, organization, "DB", null, elsewhere, "WAREHOUSE", "HOLD_STOCK", "RECEIVE");
        packaging = TestIdentities.location(jdbc, organization, "PK", null, area, "PACKAGING", "HOLD_STOCK");
        uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id", UUID.class,
                UniqueCode.of("L"));
        product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, organization, UniqueCode.of("MILK"), uom);
        supplier = jdbc.queryForObject("""
                INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, 'Farm') RETURNING id
                """, UUID.class, organization, UniqueCode.of("SUP"));
        account("1300", "Inventory", "ASSET", "DEBIT", "INVENTORY");
        account("2100", "GRNI", "LIABILITY", "CREDIT", "GRNI");
        account("2000", "Payables", "LIABILITY", "CREDIT", "AP_CONTROL");
        UUID year = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, '2026-2027', DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, organization);
        jdbc.update("INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on) "
                + "VALUES (?, 1, DATE '2026-07-01', DATE '2027-06-30')", year);

        orgAdmin = actor("orgadmin", "ORGANIZATION", organization, ALL);
        regionManager = actor("regionmgr", "ORG_UNIT", region, ALL);
        stockLocationBManager = actor("stockLocationbmgr", "LOCATION", stockLocationB, ALL);

        MvcResult created = send(orgAdmin, post("/api/v1/purchase-orders"), """
                {"organizationId":"%s","supplierId":"%s","occurredAt":"2026-09-20T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1000,"unitCost":50.0000}]}
                """.formatted(organization, supplier, product, uom));
        assertThat(created.getResponse().getStatus()).as(created.getResponse().getContentAsString()).isEqualTo(201);
        orderId = UUID.fromString(JsonPath.read(created.getResponse().getContentAsString(), "$.id"));
        orderLineId = UUID.fromString(JsonPath.read(created.getResponse().getContentAsString(), "$.lines[0].id"));
        assertThat(send(orgAdmin, post("/api/v1/purchase-orders/" + orderId + "/approve"), "")
                .getResponse().getStatus()).isEqualTo(200);
    }

    // ------------------------------------------------------------------ RECEIVE

    @Test
    @DisplayName("a location that cannot receive refuses a goods receipt and a direct purchase, naming itself and the fix")
    void cannotReceiveRefused() throws Exception {
        MvcResult grn = receive(orgAdmin, packaging);
        assertThat(grn.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(grn)).isEqualTo("PURCHASING.LOCATION_CANNOT_RECEIVE");
        assertThat(message(grn)).contains("is not set up to receive goods").contains("Locations");

        MvcResult direct = direct(orgAdmin, packaging);
        assertThat(direct.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(direct)).isEqualTo("PURCHASING.LOCATION_CANNOT_RECEIVE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM purchasing.goods_receipt WHERE location_id = ?",
                Integer.class, packaging)).as("nothing was written").isZero();

        jdbc.update("INSERT INTO organization.location_capability (location_id, capability) VALUES (?, 'RECEIVE')", packaging);
        assertThat(receive(orgAdmin, packaging).getResponse().getStatus()).as("once it can receive").isEqualTo(201);
    }

    @Test
    @DisplayName("switching RECEIVE off never strands a receipt already taken: it can still be reversed")
    void reversalSurvivesSwitchingReceiveOff() throws Exception {
        String grnId = JsonPath.read(receive(orgAdmin, stockLocationA).getResponse().getContentAsString(), "$.id");
        jdbc.update("DELETE FROM organization.location_capability WHERE location_id = ? AND capability = 'RECEIVE'", stockLocationA);

        assertThat(receive(orgAdmin, stockLocationA).getResponse().getStatus()).as("a new receipt is refused").isEqualTo(409);
        MvcResult reversed = send(orgAdmin, post(GRN + "/" + grnId + "/reverse"),
                "{\"occurredAt\":\"2026-09-22T09:00:00Z\"}");
        assertThat(reversed.getResponse().getStatus()).as(reversed.getResponse().getContentAsString()).isEqualTo(201);
    }

    // ------------------------------------------------------------------ stamps

    @Test
    @DisplayName("receipts and direct purchases keep the org unit of their time - on the document, journal lines and stock movements")
    void stampsSurviveReorganization() throws Exception {
        MvcResult grn = receive(orgAdmin, stockLocationA);
        MvcResult direct = direct(orgAdmin, stockLocationA);
        String grnJson = grn.getResponse().getContentAsString();
        String directJson = direct.getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(grnJson, "$.orgUnitId")).isEqualTo(area.toString());
        assertThat(JsonPath.<String>read(directJson, "$.orgUnitId")).isEqualTo(area.toString());
        String grnId = JsonPath.read(grnJson, "$.id");
        assertThat(lineUnits("GRN", grnId)).containsOnly(area);
        assertThat(lineUnits("DIRECT_PURCHASE", JsonPath.read(directJson, "$.id"))).containsOnly(area);
        assertThat(jdbc.queryForList("SELECT DISTINCT org_unit_id FROM inventory.stock_movement WHERE source_doc_id = ?::uuid",
                UUID.class, grnId)).containsOnly(area);

        jdbc.update("UPDATE organization.location SET operated_by_org_unit_id = ? WHERE id = ?", elsewhere, stockLocationA);
        MvcResult later = receive(orgAdmin, stockLocationA);
        assertThat(JsonPath.<String>read(later.getResponse().getContentAsString(), "$.orgUnitId"))
                .isEqualTo(elsewhere.toString());
        assertThat(lineUnits("GRN", JsonPath.read(later.getResponse().getContentAsString(), "$.id"))).containsOnly(elsewhere);

        MvcResult old = mvc.perform(get(GRN + "/" + grnId).header(HttpHeaders.AUTHORIZATION, orgAdmin)).andReturn();
        assertThat(JsonPath.<String>read(old.getResponse().getContentAsString(), "$.orgUnitId")).isEqualTo(area.toString());
        assertThat(lineUnits("GRN", grnId)).containsOnly(area);
    }

    // ------------------------------------------------------------------ reach

    @Test
    @DisplayName("an org-unit grant lists and opens the receipts of the locations the unit runs, and nothing else")
    void orgUnitGrantCascades() throws Exception {
        String inA = idOf(receive(orgAdmin, stockLocationA));
        String inB = idOf(receive(orgAdmin, stockLocationB));
        String directInA = idOf(direct(orgAdmin, stockLocationA));
        String directInB = idOf(direct(orgAdmin, stockLocationB));

        assertThat(list(orgAdmin, GRN)).containsExactlyInAnyOrder(inA, inB);
        assertThat(list(regionManager, GRN)).containsExactly(inA);
        assertThat(list(stockLocationBManager, GRN)).containsExactly(inB);
        assertThat(list(regionManager, DIRECT)).containsExactly(directInA);
        assertThat(list(stockLocationBManager, DIRECT)).containsExactly(directInB);

        assertThat(status(regionManager, GRN + "/" + inA)).isEqualTo(200);
        assertThat(status(regionManager, GRN + "/" + inB)).as("outside the unit: a 404, not a 403").isEqualTo(404);
        assertThat(status(stockLocationBManager, GRN + "/" + inA)).isEqualTo(404);
        assertThat(status(regionManager, DIRECT + "/" + directInB)).isEqualTo(404);

        assertThat(receive(regionManager, stockLocationA).getResponse().getStatus()).isEqualTo(201);
        assertThat(receive(regionManager, stockLocationB).getResponse().getStatus()).as("the region does not run stockLocation B")
                .isEqualTo(404);
    }

    @Test
    @DisplayName("the lists narrow by location and org unit (the unit and everything beneath it), never widening the reach")
    void listFilters() throws Exception {
        String inA = idOf(receive(orgAdmin, stockLocationA));
        String inB = idOf(receive(orgAdmin, stockLocationB));

        assertThat(list(orgAdmin, GRN, "orgUnitId", area.toString())).containsExactly(inA);
        assertThat(list(orgAdmin, GRN, "orgUnitId", region.toString())).as("a unit includes its sub-units").containsExactly(inA);
        assertThat(list(orgAdmin, GRN, "orgUnitId", elsewhere.toString())).containsExactly(inB);
        assertThat(list(orgAdmin, GRN, "locationId", stockLocationB.toString())).containsExactly(inB);
        assertThat(list(orgAdmin, GRN, "orgUnitId", UUID.randomUUID().toString())).isEmpty();
        assertThat(list(regionManager, GRN, "locationId", stockLocationB.toString())).isEmpty();
        assertThat(list(regionManager, GRN, "orgUnitId", elsewhere.toString())).isEmpty();
        assertThat(list(regionManager, GRN, "orgUnitId", area.toString())).containsExactly(inA);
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
        UUID role = TestIdentities.role(jdbc, name.substring(0, 3).toUpperCase(), name, organization, permissions);
        TestIdentities.assign(jdbc, account, role, scopeType, scope);
        return "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    private MvcResult send(String bearer, MockHttpServletRequestBuilder request, String body) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    private MvcResult receive(String bearer, UUID place) throws Exception {
        return send(bearer, post(GRN), """
                {"purchaseOrderId":"%s","locationId":"%s","occurredAt":"2026-09-21T09:00:00Z",
                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":1,"unitCost":50.0000}]}
                """.formatted(orderId, place, orderLineId, uom));
    }

    private MvcResult direct(String bearer, UUID place) throws Exception {
        return send(bearer, post(DIRECT), """
                {"organizationId":"%s","locationId":"%s","supplierId":"%s","occurredAt":"2026-09-21T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitCost":40.0000}]}
                """.formatted(organization, place, supplier, product, uom));
    }

    private int status(String bearer, String path) throws Exception {
        return mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer)).andReturn().getResponse().getStatus();
    }

    private List<String> list(String bearer, String path, String... filters) throws Exception {
        MockHttpServletRequestBuilder request = get(path).header(HttpHeaders.AUTHORIZATION, bearer)
                .param("organizationId", organization.toString());
        for (int i = 0; i < filters.length; i += 2) {
            request.param(filters[i], filters[i + 1]);
        }
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus()).as(path).isEqualTo(200);
        return JsonPath.read(result.getResponse().getContentAsString(), "$.items[*].id");
    }

    private static String idOf(MvcResult created) throws Exception {
        assertThat(created.getResponse().getStatus()).as(created.getResponse().getContentAsString()).isEqualTo(201);
        return JsonPath.read(created.getResponse().getContentAsString(), "$.id");
    }

    private List<UUID> lineUnits(String sourceDocType, String documentId) {
        return jdbc.queryForList("""
                SELECT DISTINCT l.org_unit_id FROM accounting.journal_entry e
                JOIN accounting.journal_line l ON l.journal_entry_id = e.id
                WHERE e.source_doc_type = ? AND e.source_doc_id = ?::uuid AND e.reversal_of_id IS NULL
                """, UUID.class, sourceDocType, documentId);
    }

    private static String code(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.code");
    }

    private static String message(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.message");
    }
}
