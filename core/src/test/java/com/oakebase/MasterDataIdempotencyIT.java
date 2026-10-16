package com.oakebase;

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

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Core plan 19e (Test 5 for master data): every master-data create accepts an optional
 * {@code Idempotency-Key}. With one, a retry returns the first response — same id, one row — and the
 * same key with a different body is {@code COMMON.IDEMPOTENCY_KEY_CONFLICT}; without one, a create
 * behaves exactly as before. Table-driven over all twenty creates so none can be left out.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("master-data idempotency")
class MasterDataIdempotencyIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    private String bearer;
    private UUID org;
    private UUID location;
    private UUID stockLocation;
    private UUID litre;
    private UUID crate;
    private UUID product;
    private UUID trackedProduct;
    private UUID customer;
    private UUID supplier;

    /** One create: its path, and its body given a distinguishing text (a code, name or number). */
    private record Create(String name, String path, Function<String, String> body) {
    }

    @BeforeEach
    void seed() {
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        org = TestIdentities.organization(jdbc, "IDM");
        location = TestIdentities.locationOf(jdbc, "STORE", org, "HQ", "HQ", null, false);
        stockLocation = TestIdentities.locationOf(jdbc, "WAREHOUSE", org, "MAIN", "Main", null, false);
        litre = insert("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre')", UniqueCode.of("L"));
        crate = insert("INSERT INTO catalog.uom (code, name) VALUES (?, 'Crate')", UniqueCode.of("CR"));
        product = insert("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, 'MILK', 'Milk', ?)",
                org, litre);
        trackedProduct = insert("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days)
                VALUES (?, 'GHEE', 'Ghee', ?, true, 365)""", org, litre);
        customer = insert("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, 'SHOP', 'Shop')", org);
        supplier = insert("INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, 'FARM', 'Farm')", org);
    }

    private List<Create> creates() {
        String o = org.toString();
        List<Create> all = new ArrayList<>();
        all.add(new Create("product", "/api/v1/products", t -> """
                {"organizationId":"%s","code":"%s","name":"Product %s","baseUomId":"%s"}""".formatted(o, t, t, litre)));
        all.add(new Create("category", "/api/v1/categories", t -> """
                {"organizationId":"%s","code":"%s","name":"Category %s"}""".formatted(o, t, t)));
        all.add(new Create("customer", "/api/v1/customers", t -> """
                {"organizationId":"%s","code":"%s","name":"Customer %s"}""".formatted(o, t, t)));
        all.add(new Create("supplier", "/api/v1/suppliers", t -> """
                {"organizationId":"%s","code":"%s","name":"Supplier %s"}""".formatted(o, t, t)));
        UUID storeType = jdbc.queryForObject(
                "SELECT id FROM organization.location_type WHERE code = 'STORE' AND organization_id IS NULL", UUID.class);
        all.add(new Create("location", "/api/v1/locations", t -> """
                {"organizationId":"%s","code":"%s","name":"Location %s","locationTypeId":"%s"}""".formatted(o, t, t, storeType)));
        all.add(new Create("org unit", "/api/v1/org-units", t -> """
                {"organizationId":"%s","code":"%s","kind":"AREA","name":"Org unit %s"}""".formatted(o, t, t)));
        all.add(new Create("location type", "/api/v1/location-types", t -> """
                {"organizationId":"%s","code":"%s","name":"Type %s","capabilities":["SELL"]}""".formatted(o, t, t)));
        all.add(new Create("user", "/api/v1/users?organizationId=" + o, t -> """
                {"username":"%s","password":"correct-horse-battery","displayName":"User %s"}""".formatted(t.toLowerCase(), t)));
        all.add(new Create("role", "/api/v1/roles?organizationId=" + o, t -> """
                {"code":"%s","name":"Role %s","permissions":["INVENTORY.READ"]}""".formatted(t, t)));
        all.add(new Create("account", "/api/v1/accounts", t -> """
                {"organizationId":"%s","code":"%s","name":"Account %s","accountType":"ASSET"}""".formatted(o, t, t)));
        all.add(new Create("uom", "/api/v1/uoms", t -> """
                {"organizationId":"%s","code":"%s","name":"Unit %s"}""".formatted(o, t, t)));
        all.add(new Create("tax code", "/api/v1/tax-codes", t -> """
                {"organizationId":"%s","code":"%s","name":"Tax %s","rate":0}""".formatted(o, t, t)));
        all.add(new Create("batch", "/api/v1/inventory/batches", t -> """
                {"productId":"%s","batchNo":"%s"}""".formatted(trackedProduct, t)));
        all.add(new Create("customer address", "/api/v1/customers/" + customer + "/addresses", t -> """
                {"addressType":"BILLING","address":{"line1":"%s Road"}}""".formatted(t)));
        all.add(new Create("customer contact", "/api/v1/customers/" + customer + "/contacts", t -> """
                {"name":"Contact %s"}""".formatted(t)));
        all.add(new Create("customer interaction", "/api/v1/customers/" + customer + "/interactions", t -> """
                {"interactionType":"CALL","occurredAt":"%s","notes":"%s"}""".formatted(Instant.parse("2026-09-01T10:00:00Z"), t)));
        all.add(new Create("supplier address", "/api/v1/suppliers/" + supplier + "/addresses", t -> """
                {"addressType":"BILLING","address":{"line1":"%s Road"}}""".formatted(t)));
        all.add(new Create("supplier contact", "/api/v1/suppliers/" + supplier + "/contacts", t -> """
                {"name":"Contact %s"}""".formatted(t)));
        all.add(new Create("uom conversion", "/api/v1/products/" + product + "/conversions", t -> """
                {"fromUomId":"%s","toUomId":"%s","factor":%d}""".formatted(crate, litre, variant(t, 90) + 2)));
        all.add(new Create("fiscal year", "/api/v1/fiscal-years", t -> """
                {"organizationId":"%s","startsOn":"%d-07-01"}""".formatted(o, 2040 + variant(t, 50))));
        all.add(new Create("recurring template", "/api/v1/recurring-order-templates", t -> """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","startsOn":"2026-10-01","memo":"%s",
                 "slots":[{"kind":"DAILY","productId":"%s","uomId":"%s","quantity":1}]}"""
                .formatted(o, location, customer, t, product, litre)));
        // Core plan 19f, open question 8: the company itself, and a role grant.
        all.add(new Create("organization", "/api/v1/organizations", t -> """
                {"code":"%s","name":"Company %s"}""".formatted(t, t)));
        UUID grantee = TestIdentities.account(jdbc, "grantee", org);
        all.add(new Create("role assignment", "/api/v1/users/" + grantee + "/roles", t -> """
                {"roleId":"%s","scopeType":"LOCATION","scopeId":"%s"}"""
                .formatted(TestIdentities.role(jdbc, "AS", "Role " + t, org, "INVENTORY.READ"), stockLocation)));
        return all;
    }

    private MvcResult send(String bearerToken, String path, String key, String body) throws Exception {
        MockHttpServletRequestBuilder request = post(path)
                .header(HttpHeaders.AUTHORIZATION, bearerToken)
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return mvc.perform(request).andReturn();
    }

    private String id(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString()).get("id").stringValue();
    }

    /**
     * A number derived from the test token that can never be the same for the two tokens one create is
     * called with ("K…" for the real request, "Z…" for the changed-body probe): the second lands in a
     * range the first cannot reach. A bare {@code hashCode() % n} collided about one run in fifty and the
     * "changed" body was then identical, so the server rightly replayed it.
     */
    private static int variant(String token, int range) {
        return (token.startsWith("Z") ? range : 0) + Math.abs(token.hashCode() % range);
    }

    @Test
    @DisplayName("every create: the same key twice returns the first response (same id, 201); a different body under it is 409")
    void everyCreateReplaysAndRefusesAChangedBody() throws Exception {
        List<String> wrong = new ArrayList<>();
        for (Create create : creates()) {
            String key = UUID.randomUUID().toString();
            String text = UniqueCode.of("K");
            String body = create.body().apply(text);

            MvcResult first = send(bearer, create.path(), key, body);
            if (first.getResponse().getStatus() != 201) {
                wrong.add(create.name() + ": first create " + first.getResponse().getStatus() + " "
                        + first.getResponse().getContentAsString());
                continue;
            }
            MvcResult replay = send(bearer, create.path(), key, body);
            if (replay.getResponse().getStatus() != 201 || !id(replay).equals(id(first))) {
                wrong.add(create.name() + ": replay " + replay.getResponse().getStatus() + " "
                        + replay.getResponse().getContentAsString());
            }
            MvcResult changed = send(bearer, create.path(), key, create.body().apply(UniqueCode.of("Z")));
            JsonNode changedBody = json.readTree(changed.getResponse().getContentAsString());
            if (changed.getResponse().getStatus() != 409
                    || !"COMMON.IDEMPOTENCY_KEY_CONFLICT".equals(changedBody.path("code").stringValue())) {
                wrong.add(create.name() + ": changed body " + changed.getResponse().getStatus() + " " + changedBody);
            }
        }
        assertThat(wrong).isEmpty();
    }

    @Test
    @DisplayName("a replayed create leaves exactly one row")
    void replayCreatesOneRow() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = """
                {"organizationId":"%s","code":"ONCE","name":"Once"}""".formatted(org);
        send(bearer, "/api/v1/categories", key, body);
        send(bearer, "/api/v1/categories", key, body);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.category WHERE organization_id = ? AND code = 'ONCE'",
                Integer.class, org)).isEqualTo(1);
    }

    @Test
    @DisplayName("without a key nothing changes: a second create of the same code is still CODE_TAKEN")
    void withoutAKeyBehavesAsBefore() throws Exception {
        String body = """
                {"organizationId":"%s","code":"NOKEY","name":"No key"}""".formatted(org);
        assertThat(send(bearer, "/api/v1/categories", null, body).getResponse().getStatus()).isEqualTo(201);
        MvcResult second = send(bearer, "/api/v1/categories", null, body);
        assertThat(second.getResponse().getStatus()).isEqualTo(409);
        assertThat(json.readTree(second.getResponse().getContentAsString()).get("code").stringValue())
                .isEqualTo("CATALOG.CATEGORY_CODE_TAKEN");
    }

    @Test
    @DisplayName("keys are scoped to the caller: another user's same key is a new request, not a replay of someone else's")
    void keysAreScopedToTheCaller() throws Exception {
        UUID other = TestIdentities.account(jdbc, "other", org);
        TestIdentities.assign(jdbc, other, TestIdentities.role(jdbc, "CAT", "Cataloguer", org,
                "CATALOG.CATEGORY_MANAGE", "CATALOG.CATEGORY_READ"), "ORGANIZATION", org);
        String otherBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, other);
        String key = UUID.randomUUID().toString();

        MvcResult mine = send(bearer, "/api/v1/categories", key, """
                {"organizationId":"%s","code":"MINE","name":"Mine"}""".formatted(org));
        MvcResult theirs = send(otherBearer, "/api/v1/categories", key, """
                {"organizationId":"%s","code":"THEIRS","name":"Theirs"}""".formatted(org));

        assertThat(mine.getResponse().getStatus()).isEqualTo(201);
        assertThat(theirs.getResponse().getStatus()).as(theirs.getResponse().getContentAsString()).isEqualTo(201);
        assertThat(id(theirs)).isNotEqualTo(id(mine));
    }

    private UUID insert(String sql, Object... args) {
        return jdbc.queryForObject(sql + " RETURNING id", UUID.class, args);
    }
}
