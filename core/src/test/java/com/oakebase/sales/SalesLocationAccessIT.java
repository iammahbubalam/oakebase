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

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Core plan 23d: who can do what, at which location. A location is the only place that sells, so every
 * sales permission is held at a location — a shop manager at location A sells, collects and reads at A and
 * is a stranger at B (404 on a document, 403 on an attempt), an organization grant covers every location,
 * and a role at a stock location sells nothing because a stock location never sells. Rule 12 (permission AND
 * scope) and rule 16 (out of scope is a 404 identical to an unknown id), one actor per row.
 */
@DisplayName("sales: who may act at which location")
@AutoConfigureMockMvc
class SalesLocationAccessIT extends AbstractIntegrationTest {

    private static final String QUICK_SALE = "/api/v1/sales-orders/quick-sale";
    private static final String SALES_ORDERS = "/api/v1/sales-orders";
    private static final String DELIVERIES = "/api/v1/deliveries";
    private static final String SALES_INVOICES = "/api/v1/sales-invoices";
    private static final String CUSTOMER_RECEIPTS = "/api/v1/customer-receipts";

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
    private UUID customer;
    private UUID product;
    private UUID uom;

    private String superAdmin;
    private String orgAdmin;
    private String managerA;
    private String managerB;
    private String cashierA;
    private String readerA;
    private String stockLocationKeeper;
    private String noRoles;
    private String otherOrganizationAdmin;

    @BeforeEach
    void seed() {
        organization = TestIdentities.organization(jdbc, "SBA");
        locationA = location("Shop A");
        locationB = location("Shop B");
        stockLocation = TestIdentities.locationOf(jdbc, "WAREHOUSE", organization, UniqueCode.of("WH"), "Store", null, false);
        uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id",
                UUID.class, UniqueCode.of("L"));
        product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Milk', ?)
                RETURNING id
                """, UUID.class, organization, UniqueCode.of("MILK"), uom);
        for (UUID location : new UUID[] {locationA, locationB, stockLocation}) {
            jdbc.update("""
                    INSERT INTO inventory.stock_balance (location_id, product_id, quantity_on_hand, avg_unit_cost)
                    VALUES (?, ?, 1000, 50.0000)
                    """, location, product);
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
        jdbc.update("""
                INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on)
                VALUES (?, 1, DATE '2026-07-01', DATE '2027-06-30')
                """, year);

        String[] all = {"SALES.READ", "SALES.SELL", "SALES.RECEIVE", "SALES.MANAGE", "SALES.MANAGE_TEMPLATES"};
        superAdmin = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        orgAdmin = actor("orgadmin", "ORGANIZATION", organization, all);
        managerA = actor("managera", "LOCATION", locationA, all);
        managerB = actor("managerb", "LOCATION", locationB, all);
        cashierA = actor("cashiera", "LOCATION", locationA, "SALES.READ", "SALES.SELL", "SALES.RECEIVE");
        readerA = actor("readera", "LOCATION", locationA, "SALES.READ");
        stockLocationKeeper = actor("keeper", "LOCATION", stockLocation, all);
        UUID nobody = TestIdentities.account(jdbc, "nobody", organization);
        noRoles = "Bearer " + tokens.issue(PrincipalType.STAFF, nobody);
        UUID other = TestIdentities.organization(jdbc, "OTH");
        UUID otherAccount = TestIdentities.account(jdbc, "otheradmin", other);
        TestIdentities.assign(jdbc, otherAccount, TestIdentities.role(jdbc, "OAD", "Other admin", other, all),
                "ORGANIZATION", other);
        otherOrganizationAdmin = "Bearer " + tokens.issue(PrincipalType.STAFF, otherAccount);
    }

    @Test
    @DisplayName("selling: super admin, org admin and the location's own staff may; another location's staff, a "
            + "reader, a stock location role, no roles and another organization may not")
    void whoMaySellAtLocationA() throws Exception {
        assertThat(quickSale(superAdmin, locationA)).isEqualTo(201);
        assertThat(quickSale(orgAdmin, locationA)).isEqualTo(201);
        assertThat(quickSale(managerA, locationA)).isEqualTo(201);
        assertThat(quickSale(cashierA, locationA)).isEqualTo(201);

        assertThat(quickSale(managerB, locationA)).as("a manager of B at A").isEqualTo(403);
        assertThat(quickSale(readerA, locationA)).as("read is not sell").isEqualTo(403);
        assertThat(quickSale(stockLocationKeeper, locationA)).as("a stockLocation grant is not a location grant").isEqualTo(403);
        assertThat(quickSale(noRoles, locationA)).isEqualTo(403);
        assertThat(quickSale(otherOrganizationAdmin, locationA)).isEqualTo(403);
    }

    @Test
    @DisplayName("a location manager sells at their location only; the org admin at either")
    void managerIsBoundToTheirLocation() throws Exception {
        assertThat(quickSale(managerB, locationB)).isEqualTo(201);
        assertThat(quickSale(managerA, locationB)).isEqualTo(403);
        assertThat(quickSale(orgAdmin, locationB)).isEqualTo(201);
    }

    @Test
    @DisplayName("reading: a document at location A is a 404 — the unknown id's answer — to B's manager, a "
            + "stock location role, no roles and another organization")
    void readsFollowTheLocation() throws Exception {
        JsonNodeIds sale = new JsonNodeIds(quickSaleResult(managerA, locationA));
        for (String path : new String[] {SALES_ORDERS + "/" + sale.order, DELIVERIES + "/" + sale.delivery,
                SALES_INVOICES + "/" + sale.invoice}) {
            assertThat(status(superAdmin, path)).as(path + " super admin").isEqualTo(200);
            assertThat(status(orgAdmin, path)).as(path + " org admin").isEqualTo(200);
            assertThat(status(managerA, path)).as(path + " manager A").isEqualTo(200);
            assertThat(status(readerA, path)).as(path + " reader A").isEqualTo(200);
            assertThat(status(managerB, path)).as(path + " manager B").isEqualTo(404);
            assertThat(status(stockLocationKeeper, path)).as(path + " stockLocation role").isEqualTo(404);
            assertThat(status(noRoles, path)).as(path + " no roles").isEqualTo(404);
            assertThat(status(otherOrganizationAdmin, path)).as(path + " other org").isEqualTo(404);
        }
        String strangers = body(managerB, SALES_ORDERS + "/" + sale.order);
        String unknown = body(managerB, SALES_ORDERS + "/" + UUID.randomUUID());
        assertThat(JsonPath.<String>read(strangers, "$.code")).isEqualTo(JsonPath.read(unknown, "$.code"));
    }

    @Test
    @DisplayName("lists: a location's staff see their location; B's staff see nothing of A; naming a location you "
            + "hold nothing at is an empty page, not an error")
    void listsFollowTheLocation() throws Exception {
        quickSale(managerA, locationA);
        quickSale(managerB, locationB);

        assertThat(count(orgAdmin, SALES_ORDERS, null)).isEqualTo(2);
        assertThat(count(orgAdmin, SALES_ORDERS, locationA)).isEqualTo(1);
        assertThat(count(managerA, SALES_ORDERS, locationA)).isEqualTo(1);
        assertThat(count(managerA, SALES_ORDERS, locationB)).isZero();
        assertThat(count(managerA, SALES_ORDERS, null)).as("no location named lists what the grant reaches").isEqualTo(1);
        assertThat(count(managerA, DELIVERIES, locationA)).isEqualTo(1);
        assertThat(count(managerA, SALES_INVOICES, locationA)).isEqualTo(1);
        assertThat(count(managerA, SALES_INVOICES, locationB)).isZero();
        assertThat(count(noRoles, SALES_ORDERS, locationA)).isZero();
        assertThat(count(stockLocationKeeper, SALES_ORDERS, locationA)).isZero();
    }

    @Test
    @DisplayName("collecting money is a location act too: RECEIVE at A takes cash at A only")
    void receiptsFollowTheLocation() throws Exception {
        JsonNodeIds sale = new JsonNodeIds(quickSaleResult(managerA, locationA));
        assertThat(receipt(cashierA, locationA, sale.invoice)).isEqualTo(201);
        assertThat(receipt(managerB, locationA, sale.invoice)).isEqualTo(403);
        assertThat(receipt(readerA, locationA, sale.invoice)).isEqualTo(403);
        assertThat(receipt(stockLocationKeeper, locationA, sale.invoice)).isEqualTo(403);
        assertThat(receipt(managerA, locationB, sale.invoice)).as("A's manager taking money at B").isEqualTo(403);
    }

    @Test
    @DisplayName("cancelling and closing (MANAGE) are the location's manager's; a cashier without MANAGE and "
            + "B's manager cannot — and B's manager cannot even tell the order exists")
    void manageFollowsTheLocation() throws Exception {
        UUID order = draftOrder(managerA, locationA);
        assertThat(command(cashierA, order, "cancel")).as("SELL is not MANAGE").isEqualTo(403);
        assertThat(command(managerB, order, "cancel")).as("another location's manager").isEqualTo(404);
        assertThat(command(managerA, order, "cancel")).isEqualTo(200);
    }

    @Test
    @DisplayName("templates belong to a location: its manager manages them, another location's manager cannot")
    void templatesFollowTheLocation() throws Exception {
        String body = """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","startsOn":"2026-09-21",
                 "slots":[{"kind":"WEEKDAY","weekday":1,"productId":"%s","uomId":"%s","quantity":5}]}
                """.formatted(organization, locationA, customer, product, uom);
        assertThat(send(managerB, post("/api/v1/recurring-order-templates"), body).getResponse().getStatus())
                .isEqualTo(403);
        assertThat(send(cashierA, post("/api/v1/recurring-order-templates"), body).getResponse().getStatus())
                .as("SELL is not MANAGE_TEMPLATES").isEqualTo(403);
        MvcResult created = send(managerA, post("/api/v1/recurring-order-templates"), body);
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        String path = "/api/v1/recurring-order-templates/" + JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        assertThat(status(managerA, path)).isEqualTo(200);
        assertThat(status(managerB, path)).isEqualTo(404);
        assertThat(status(otherOrganizationAdmin, path)).isEqualTo(404);
    }

    // ---------------------------------------------------------------- helpers

    private UUID location(String name) {
        return TestIdentities.locationOf(jdbc, "STORE", organization, UniqueCode.of("BR"), name, null, false);
    }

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

    private MvcResult send(String bearer, org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                           String body) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    private MvcResult quickSaleResult(String bearer, UUID location) throws Exception {
        return send(bearer, post(QUICK_SALE), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":2,"unitPrice":75.0000}]}
                """.formatted(organization, location, customer, product, uom));
    }

    private int quickSale(String bearer, UUID location) throws Exception {
        return quickSaleResult(bearer, location).getResponse().getStatus();
    }

    private UUID draftOrder(String bearer, UUID location) throws Exception {
        MvcResult created = send(bearer, post(SALES_ORDERS), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitPrice":70.0000}]}
                """.formatted(organization, location, customer, product, uom));
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        return UUID.fromString(JsonPath.read(created.getResponse().getContentAsString(), "$.id"));
    }

    private int command(String bearer, UUID order, String command) throws Exception {
        return mvc.perform(post(SALES_ORDERS + "/" + order + "/" + command)
                .header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", UUID.randomUUID().toString()))
                .andReturn().getResponse().getStatus();
    }

    private int receipt(String bearer, UUID location, String invoice) throws Exception {
        return send(bearer, post(CUSTOMER_RECEIPTS), """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","amount":10.0000,"paymentMethod":"CASH",
                 "occurredAt":"2026-09-25T09:00:00Z","paidDocumentType":"SALES_INVOICE","paidDocumentId":"%s"}
                """.formatted(organization, location, customer, invoice)).getResponse().getStatus();
    }

    private int status(String bearer, String path) throws Exception {
        return mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer)).andReturn().getResponse().getStatus();
    }

    private String body(String bearer, String path) throws Exception {
        return mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer)).andReturn().getResponse()
                .getContentAsString();
    }

    private int count(String bearer, String path, UUID location) throws Exception {
        var request = get(path).header(HttpHeaders.AUTHORIZATION, bearer).param("organizationId", organization.toString());
        if (location != null) {
            request.param("locationId", location.toString());
        }
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus()).as(path).isEqualTo(200);
        return JsonPath.<java.util.List<?>>read(result.getResponse().getContentAsString(), "$.items").size();
    }

    /** The three ids a quick sale returns. */
    private static final class JsonNodeIds {
        final String order;
        final String delivery;
        final String invoice;

        JsonNodeIds(MvcResult result) throws Exception {
            assertThat(result.getResponse().getStatus()).isEqualTo(201);
            String json = result.getResponse().getContentAsString();
            order = JsonPath.read(json, "$.order.id");
            delivery = JsonPath.read(json, "$.delivery.id");
            invoice = JsonPath.read(json, "$.invoice.id");
        }
    }
}
