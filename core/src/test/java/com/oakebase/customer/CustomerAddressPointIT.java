package com.oakebase.customer;

import com.oakebase.customer.internal.permission.CustomerPermission;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Core plan 31: where a customer's address is on the map. Seeded with raw SQL, one actor per row: a fixture built by the
 * code under test could agree with a bug. The point is saved by its own commands (so editing the address text cannot erase
 * it), refused when impossible - at the API and again by the database - versioned, audited with before and after, and
 * changeable by a person who may only <em>locate</em>, never edit, a customer.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("a customer address's place on the map")
class CustomerAddressPointIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    private UUID organization;
    private UUID otherOrganization;
    private UUID customer;
    private UUID otherCustomer;
    private UUID address;
    private UUID locatorAccount;
    private String manager;
    private String locator;
    private String reader;
    private String noRoles;
    private String otherOrganizationManager;

    @BeforeEach
    void seed() {
        organization = TestIdentities.organization(jdbc, "GPA");
        otherOrganization = TestIdentities.organization(jdbc, "GPB");
        customer = customerIn(organization);
        otherCustomer = customerIn(organization);
        address = jdbc.queryForObject("""
                INSERT INTO customer.customer_address (customer_id, address_type, address_city, is_default)
                VALUES (?, 'SHIPPING', 'Dhaka', true) RETURNING id
                """, UUID.class, customer);

        manager = actor(organization, CustomerPermission.READ, CustomerPermission.MANAGE);
        locatorAccount = account(organization, CustomerPermission.READ, CustomerPermission.LOCATE);
        locator = "Bearer " + tokens.issue(PrincipalType.STAFF, locatorAccount);
        reader = actor(organization, CustomerPermission.READ);
        noRoles = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.accountWithoutRoles(jdbc));
        otherOrganizationManager = actor(otherOrganization, CustomerPermission.READ, CustomerPermission.MANAGE);
    }

    private UUID customerIn(UUID org) {
        return jdbc.queryForObject("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop') RETURNING id",
                UUID.class, org, UniqueCode.of("GC"));
    }

    private UUID account(UUID org, CustomerPermission... permissions) {
        UUID account = TestIdentities.account(jdbc, "gp", org);
        String[] codes = new String[permissions.length];
        for (int i = 0; i < permissions.length; i++) {
            codes[i] = permissions[i].code();
        }
        UUID role = TestIdentities.role(jdbc, "GP", "Pin role", org, codes);
        TestIdentities.assign(jdbc, account, role, "ORGANIZATION", org);
        return account;
    }

    private String actor(UUID org, CustomerPermission... permissions) {
        return "Bearer " + tokens.issue(PrincipalType.STAFF, account(org, permissions));
    }

    private static final String POINT = """
            {"latitude":"23.7806","longitude":"90.4150","source":"DEVICE","accuracyMeters":"12.34"}""";

    private String url(UUID forCustomer, UUID forAddress) {
        return "/api/v1/customers/" + forCustomer + "/addresses/" + forAddress + "/point";
    }

    private String etag(UUID forAddress) {
        return "\"" + jdbc.queryForObject("SELECT version FROM customer.customer_address WHERE id = ?", Long.class, forAddress) + "\"";
    }

    private MvcResult send(String bearer, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer)).andReturn();
    }

    private MvcResult setPoint(String bearer, UUID forAddress, String ifMatch, String body) throws Exception {
        MockHttpServletRequestBuilder request = put(url(customer, forAddress)).contentType(MediaType.APPLICATION_JSON).content(body);
        if (ifMatch != null) {
            request.header(HttpHeaders.IF_MATCH, ifMatch);
        }
        return send(bearer, request);
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private String code(MvcResult result) throws Exception {
        return body(result).get("code").stringValue();
    }

    private boolean hasPoint(UUID forAddress) {
        return jdbc.queryForObject("SELECT latitude IS NOT NULL FROM customer.customer_address WHERE id = ?", Boolean.class, forAddress);
    }

    private long audited(String action) {
        return jdbc.queryForObject("SELECT count(*) FROM platform.audit_log WHERE action = ? AND entity_id = ?",
                Long.class, action, address);
    }

    @Test
    @DisplayName("saves a point of every source, rounds to six places and one decimal of accuracy, records who and when, and moves the version")
    void savesEverySource() throws Exception {
        for (String source : new String[] {"MANUAL", "DEVICE", "MAP", "LINK"}) {
            String before = etag(address);
            MvcResult result = setPoint(manager, address, before, """
                    {"latitude":"23.780600123456","longitude":"90.415049999999","source":"%s"}""".formatted(source));
            assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
            assertThat(result.getResponse().getHeader(HttpHeaders.ETAG)).isNotEqualTo(before);
            JsonNode point = body(result).get("point");
            assertThat(point.get("latitude").asDecimal()).isEqualByComparingTo("23.780600");
            assertThat(point.get("longitude").asDecimal()).isEqualByComparingTo("90.415050");
            assertThat(point.get("source").stringValue()).isEqualTo(source);
            assertThat(point.get("accuracyMeters").isNull()).isTrue();
        }

        MvcResult withAccuracy = setPoint(locator, address, etag(address), POINT);
        JsonNode point = body(withAccuracy).get("point");
        assertThat(point.get("accuracyMeters").asDecimal()).isEqualByComparingTo("12.3");
        assertThat(point.get("setBy").stringValue()).isEqualTo(locatorAccount.toString());
        assertThat(point.get("setAt").isNull()).isFalse();
        assertThat(jdbc.queryForObject("SELECT point_set_by FROM customer.customer_address WHERE id = ?", UUID.class, address))
                .isEqualTo(locatorAccount);
    }

    @Test
    @DisplayName("the list and the customer's addresses show the point; an address without one shows null")
    void listShowsThePoint() throws Exception {
        UUID plain = jdbc.queryForObject("INSERT INTO customer.customer_address (customer_id, address_type) VALUES (?, 'BILLING') RETURNING id",
                UUID.class, customer);
        setPoint(manager, address, etag(address), POINT);

        JsonNode list = body(send(reader, get("/api/v1/customers/" + customer + "/addresses")));
        for (JsonNode row : list) {
            if (row.get("id").stringValue().equals(address.toString())) {
                assertThat(row.get("point").get("latitude").asDecimal()).isEqualByComparingTo("23.7806");
            } else {
                assertThat(row.get("id").stringValue()).isEqualTo(plain.toString());
                assertThat(row.get("point").isNull()).isTrue();
            }
        }
    }

    @Test
    @DisplayName("an impossible point is refused with one error code and nothing is written: out of range, (0, 0), a bad accuracy")
    void refusesImpossiblePoints() throws Exception {
        String before = etag(address);
        String[] impossible = {
                """
                {"latitude":"91","longitude":"10","source":"MANUAL"}""",
                """
                {"latitude":"10","longitude":"-181","source":"MANUAL"}""",
                """
                {"latitude":"0","longitude":"0","source":"DEVICE"}""",
                """
                {"latitude":"10","longitude":"10","source":"DEVICE","accuracyMeters":"-1"}""",
                """
                {"latitude":"10","longitude":"10","source":"DEVICE","accuracyMeters":"100001"}"""};
        for (String request : impossible) {
            MvcResult result = setPoint(manager, address, before, request);
            assertThat(result.getResponse().getStatus()).as(request).isEqualTo(422);
            assertThat(code(result)).as(request).isEqualTo("CUSTOMER.GEO_POINT_INVALID");
        }
        assertThat(hasPoint(address)).isFalse();
        assertThat(etag(address)).isEqualTo(before);
        assertThat(audited("CUSTOMER.ADDRESS_POINT_SET")).as("a refused write leaves no audit entry").isZero();

        // An absurd number of digits or an exponent is refused at the boundary, quickly, before it reaches any arithmetic.
        long started = System.nanoTime();
        assertThat(setPoint(manager, address, before, """
                {"latitude":"1e99999999","longitude":"1","source":"MANUAL"}""").getResponse().getStatus()).isEqualTo(400);
        assertThat(setPoint(manager, address, before, """
                {"latitude":"1","longitude":"1","source":"DEVICE","accuracyMeters":"1e50"}""").getResponse().getStatus()).isEqualTo(400);
        assertThat((System.nanoTime() - started) / 1_000_000).as("milliseconds").isLessThan(5_000);

        // A missing half is a plain validation failure at the boundary.
        assertThat(setPoint(manager, address, before, """
                {"latitude":"10","source":"MANUAL"}""").getResponse().getStatus()).isEqualTo(400);
        assertThat(hasPoint(address)).isFalse();
    }

    @Test
    @DisplayName("the database refuses what the API refuses - half a point, out of range, (0, 0), a bad source - whoever writes the row")
    void databaseRefusesImpossiblePoints() {
        String[] sets = {
                "latitude = 10",                                                                        // half a point
                "latitude = 95, longitude = 10, point_source = 'MANUAL', point_set_at = now()",        // out of range
                "latitude = 10, longitude = 190, point_source = 'MANUAL', point_set_at = now()",
                "latitude = 0, longitude = 0, point_source = 'MANUAL', point_set_at = now()",          // null island
                "latitude = 10, longitude = 10, point_source = 'GUESS', point_set_at = now()",         // unknown source
                "latitude = 10, longitude = 10, point_source = 'MANUAL'",                              // no time
                "latitude = 10, longitude = 10, point_source = 'DEVICE', point_set_at = now(), point_accuracy_m = -2"};
        for (String set : sets) {
            assertThatThrownBy(() -> jdbc.update("UPDATE customer.customer_address SET " + set + " WHERE id = ?", address))
                    .as(set).isInstanceOf(DataIntegrityViolationException.class);
        }
        assertThat(hasPoint(address)).isFalse();
    }

    @Test
    @DisplayName("If-Match is required (428) and a stale one is refused (412); neither writes")
    void versioned() throws Exception {
        assertThat(setPoint(manager, address, null, POINT).getResponse().getStatus()).isEqualTo(428);
        String stale = etag(address);
        setPoint(manager, address, stale, POINT);
        MvcResult again = setPoint(manager, address, stale, """
                {"latitude":"1","longitude":"1","source":"MANUAL"}""");
        assertThat(again.getResponse().getStatus()).isEqualTo(412);
        assertThat(audited("CUSTOMER.ADDRESS_POINT_SET")).as("the stale write is not audited, only the first").isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT latitude FROM customer.customer_address WHERE id = ?", java.math.BigDecimal.class, address))
                .isEqualByComparingTo("23.7806");
    }

    @Test
    @DisplayName("editing the address text leaves the point exactly as it was")
    void textEditLeavesThePointAlone() throws Exception {
        setPoint(manager, address, etag(address), POINT);
        MvcResult edit = send(manager, put("/api/v1/customers/" + customer + "/addresses/" + address)
                .header(HttpHeaders.IF_MATCH, etag(address)).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"addressType":"SHIPPING","isDefault":true,"address":{"city":"Chattogram"}}"""));
        assertThat(edit.getResponse().getStatus()).as(edit.getResponse().getContentAsString()).isEqualTo(200);
        JsonNode view = body(edit);
        assertThat(view.get("address").get("city").stringValue()).isEqualTo("Chattogram");
        assertThat(view.get("point").get("latitude").asDecimal()).isEqualByComparingTo("23.7806");
        assertThat(view.get("point").get("source").stringValue()).isEqualTo("DEVICE");
    }

    @Test
    @DisplayName("an address can be created with its point, or with nothing but a point - a lead found in the field")
    void createWithPoint() throws Exception {
        MvcResult pinOnly = send(manager, post("/api/v1/customers/" + customer + "/addresses")
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"addressType":"SHIPPING","isDefault":false,
                         "point":{"latitude":"22.3261","longitude":"91.8123","source":"MAP"}}"""));
        assertThat(pinOnly.getResponse().getStatus()).as(pinOnly.getResponse().getContentAsString()).isEqualTo(201);
        JsonNode created = body(pinOnly);
        assertThat(created.get("point").get("source").stringValue()).isEqualTo("MAP");
        UUID createdId = UUID.fromString(created.get("id").stringValue());
        assertThat(jdbc.queryForObject("SELECT address_line1 IS NULL AND address_city IS NULL FROM customer.customer_address WHERE id = ?",
                Boolean.class, createdId)).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM platform.audit_log WHERE action = 'CUSTOMER.ADDRESS_POINT_SET' AND entity_id = ?",
                Long.class, createdId)).isEqualTo(1);

        MvcResult bad = send(manager, post("/api/v1/customers/" + customer + "/addresses")
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"addressType":"SHIPPING","point":{"latitude":"0","longitude":"0","source":"MANUAL"}}"""));
        assertThat(bad.getResponse().getStatus()).isEqualTo(422);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM customer.customer_address WHERE customer_id = ?", Long.class, customer))
                .as("a refused create leaves no address behind").isEqualTo(2);
    }

    @Test
    @DisplayName("clearing removes the point; clearing where there is none changes nothing, not even the version")
    void clears() throws Exception {
        setPoint(manager, address, etag(address), POINT);
        String withPoint = etag(address);

        MvcResult cleared = send(manager, delete(url(customer, address)).header(HttpHeaders.IF_MATCH, withPoint));
        assertThat(cleared.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(cleared).get("point").isNull()).isTrue();
        assertThat(hasPoint(address)).isFalse();
        assertThat(jdbc.queryForObject("SELECT point_source IS NULL AND point_set_by IS NULL AND point_accuracy_m IS NULL FROM customer.customer_address WHERE id = ?",
                Boolean.class, address)).isTrue();

        String afterClear = etag(address);
        MvcResult again = send(manager, delete(url(customer, address)).header(HttpHeaders.IF_MATCH, afterClear));
        assertThat(again.getResponse().getStatus()).isEqualTo(200);
        assertThat(etag(address)).isEqualTo(afterClear);
        assertThat(audited("CUSTOMER.ADDRESS_POINT_CLEARED")).isEqualTo(1);

        assertThat(send(manager, delete(url(customer, address))).getResponse().getStatus()).isEqualTo(428);
    }

    @Test
    @DisplayName("every set and clear is audited with the point before and after")
    void audited() throws Exception {
        setPoint(manager, address, etag(address), POINT);
        setPoint(manager, address, etag(address), """
                {"latitude":"22.3261","longitude":"91.8123","source":"MAP"}""");
        send(manager, delete(url(customer, address)).header(HttpHeaders.IF_MATCH, etag(address)));

        assertThat(audited("CUSTOMER.ADDRESS_POINT_SET")).isEqualTo(2);
        assertThat(audited("CUSTOMER.ADDRESS_POINT_CLEARED")).isEqualTo(1);
        String sql = """
                SELECT after_state ->> ? FROM platform.audit_log
                WHERE action = 'CUSTOMER.ADDRESS_POINT_SET' AND entity_id = ? ORDER BY occurred_at %s, id %s LIMIT 1
                """;
        // The first set: from nothing to the DEVICE point; the second: from that point to the MAP point.
        assertThat(jdbc.queryForObject(sql.formatted("", ""), String.class, "before", address)).isEqualTo("none");
        assertThat(jdbc.queryForObject(sql.formatted("", ""), String.class, "after", address))
                .isEqualTo("23.780600,90.415000 DEVICE ±12.3 m");
        assertThat(jdbc.queryForObject(sql.formatted("DESC", "DESC"), String.class, "before", address))
                .isEqualTo("23.780600,90.415000 DEVICE ±12.3 m");
        assertThat(jdbc.queryForObject(sql.formatted("DESC", "DESC"), String.class, "after", address))
                .isEqualTo("22.326100,91.812300 MAP");
        assertThat(jdbc.queryForObject("SELECT after_state ->> 'customerId' FROM platform.audit_log WHERE action = 'CUSTOMER.ADDRESS_POINT_CLEARED' AND entity_id = ?",
                String.class, address)).isEqualTo(customer.toString());
    }

    @Test
    @DisplayName("who may: LOCATE or MANAGE may set and clear; READ alone is a 403; a stranger and another organization see a 404")
    void authorization() throws Exception {
        long deniedBefore = jdbc.queryForObject("SELECT count(*) FROM platform.audit_log WHERE action = 'SECURITY.PERMISSION_DENIED'", Long.class);
        assertThat(setPoint(locator, address, etag(address), POINT).getResponse().getStatus()).isEqualTo(200);
        assertThat(send(locator, delete(url(customer, address)).header(HttpHeaders.IF_MATCH, etag(address))).getResponse().getStatus())
                .isEqualTo(200);

        assertThat(setPoint(reader, address, etag(address), POINT).getResponse().getStatus()).isEqualTo(403);
        assertThat(send(reader, delete(url(customer, address)).header(HttpHeaders.IF_MATCH, etag(address))).getResponse().getStatus())
                .isEqualTo(403);

        MvcResult stranger = setPoint(noRoles, address, etag(address), POINT);
        MvcResult foreign = setPoint(otherOrganizationManager, address, etag(address), POINT);
        MvcResult unknown = send(manager, put(url(UUID.randomUUID(), address)).header(HttpHeaders.IF_MATCH, etag(address))
                .contentType(MediaType.APPLICATION_JSON).content(POINT));
        assertThat(stranger.getResponse().getStatus()).isEqualTo(404);
        assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
        assertThat(code(stranger)).isEqualTo(code(unknown)).isEqualTo("CUSTOMER.NOT_FOUND");
        assertThat(code(foreign)).isEqualTo("CUSTOMER.NOT_FOUND");
        assertThat(hasPoint(address)).isFalse();
        // The reader's 403 and the stranger's 404 left a trace each (plus the foreign manager's 404): refusals are audited.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM platform.audit_log WHERE action = 'SECURITY.PERMISSION_DENIED'", Long.class))
                .isGreaterThanOrEqualTo(deniedBefore + 3);
    }

    @Test
    @DisplayName("LOCATE is only the pin: it cannot create an address, edit its text, delete it or edit the customer; another customer's address is not found")
    void locateIsNarrow() throws Exception {
        assertThat(send(locator, post("/api/v1/customers/" + customer + "/addresses").contentType(MediaType.APPLICATION_JSON)
                .content("{\"addressType\":\"SHIPPING\"}")).getResponse().getStatus()).isEqualTo(403);
        assertThat(send(locator, put("/api/v1/customers/" + customer + "/addresses/" + address)
                .header(HttpHeaders.IF_MATCH, etag(address)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"addressType\":\"SHIPPING\",\"address\":{\"city\":\"Elsewhere\"}}")).getResponse().getStatus()).isEqualTo(403);
        assertThat(send(locator, delete("/api/v1/customers/" + customer + "/addresses/" + address)).getResponse().getStatus()).isEqualTo(403);
        assertThat(send(locator, post("/api/v1/customers/" + customer + "/archive")).getResponse().getStatus()).isEqualTo(403);

        MvcResult wrongCustomer = setPoint(locator, address, etag(address), POINT);
        MvcResult notTheirs = send(locator, put(url(otherCustomer, address)).header(HttpHeaders.IF_MATCH, etag(address))
                .contentType(MediaType.APPLICATION_JSON).content(POINT));
        assertThat(wrongCustomer.getResponse().getStatus()).isEqualTo(200);
        assertThat(notTheirs.getResponse().getStatus()).isEqualTo(404);
        assertThat(code(notTheirs)).isEqualTo("CUSTOMER.ADDRESS_NOT_FOUND");
    }
}
