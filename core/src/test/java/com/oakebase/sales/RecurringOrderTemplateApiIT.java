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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * HTTP vertical slice for {@code RecurringOrderTemplate} — one customer's delivery schedule, the due
 * list, and unpriced drafts priced at confirmation (plan 16). Editing is plain mutable master data
 * ({@code ETag}/{@code If-Match}); preparing drafts creates documents and takes an
 * {@code Idempotency-Key}. Fixtures are raw SQL, never built through a service, same reasoning every
 * other {@code *ApiIT} in this codebase already gives. The organization runs on Asia/Dhaka (+06),
 * the schema default, and every delivery date is in 2030 — ahead of any clock this runs on.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("recurring order template API")
class RecurringOrderTemplateApiIT extends AbstractIntegrationTest {

    private static final String TEMPLATES = "/api/v1/recurring-order-templates";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private DataSource dataSource;

    private String bearer;
    private UUID organization;
    private UUID location;
    private UUID baseUom;
    private UUID product;
    private UUID customer;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Dairy Co') RETURNING id
                """, UUID.class, unique("RT"));
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));

        location = TestIdentities.locationOf(jdbc, "STORE", organization, unique("BR"), "HQ", null, false);


        baseUom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id
                """, UUID.class, unique("L"));

        product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, organization, unique("MILK"), baseUom);

        jdbc.update("""
                INSERT INTO inventory.stock_balance (location_id, product_id, quantity_on_hand)
                VALUES (?, ?, 1000)
                """, location, product);

        customer = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop A')
                RETURNING id
                """, UUID.class, organization, unique("CUST"));
    }

    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer));
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    // 2030-01-07 is a Monday.
    private static final String MONDAY = "2030-01-07";
    private static final String TUESDAY = "2030-01-08";
    private static final String THURSDAY = "2030-01-10";

    private MvcResult createTemplate(UUID customerId, String slotsJson) throws Exception {
        return perform(post(TEMPLATES).contentType(MediaType.APPLICATION_JSON).content("""
                {"organizationId":"%s","locationId":"%s","customerId":"%s",
                 "startsOn":"2030-01-01","memo":"usual milk","slots":%s}
                """.formatted(organization, location, customerId, slotsJson))).andReturn();
    }

    /** Monday 5 L, Thursday 3 L. */
    private JsonNode createWeeklyTemplate() throws Exception {
        MvcResult result = createTemplate(customer, slots(slot(1, "5"), slot(4, "3")));
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result);
    }

    private String slot(int weekday, String quantity) {
        return """
                {"kind":"WEEKDAY","weekday":%d,"productId":"%s","uomId":"%s","quantity":%s}"""
                .formatted(weekday, product, baseUom, quantity);
    }

    private static String slots(String... slots) {
        return "[" + String.join(",", slots) + "]";
    }

    private void customerPrice(String price, String effectiveFrom) {
        jdbc.update("""
                INSERT INTO sales.customer_price (organization_id, customer_id, product_id, uom_id, unit_price, effective_from)
                VALUES (?, ?, ?, ?, ?::numeric, ?::timestamptz)
                """, organization, customer, product, baseUom, price, effectiveFrom);
    }

    private MvcResult prepare(String key, String date, UUID... templateIds) throws Exception {
        String ids = String.join(",", java.util.Arrays.stream(templateIds).map(id -> "\"" + id + "\"").toList());
        return perform(post(TEMPLATES + "/due/drafts").header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"date\":\"" + date + "\",\"templateIds\":[" + ids + "]}")).andReturn();
    }

    private JsonNode due(String date) throws Exception {
        MvcResult result = perform(get(TEMPLATES + "/due")
                .param("organizationId", organization.toString()).param("date", date)).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return body(result);
    }

    private static UUID id(JsonNode node) {
        return UUID.fromString(node.get("id").stringValue());
    }

    private JsonNode prepareMonday(UUID templateId) throws Exception {
        MvcResult prepared = prepare(UUID.randomUUID().toString(), MONDAY, templateId);
        assertThat(prepared.getResponse().getStatus()).isEqualTo(200);
        return body(prepared).get("orders").get(0);
    }

    private MvcResult confirm(UUID orderId) throws Exception {
        return perform(post("/api/v1/sales-orders/" + orderId + "/confirm")
                .header("Idempotency-Key", UUID.randomUUID().toString())).andReturn();
    }

    @Test
    @DisplayName("create, then read back with its slots")
    void createAndRead() throws Exception {
        JsonNode created = createWeeklyTemplate();
        assertThat(created.get("status").stringValue()).isEqualTo("ACTIVE");
        assertThat(created.get("everyNWeeks").intValue()).isEqualTo(1);
        assertThat(created.get("slots")).hasSize(2);
        assertThat(created.get("slots").get(0).get("kind").stringValue()).isEqualTo("WEEKDAY");

        MvcResult fetched = perform(get(TEMPLATES + "/" + id(created))).andReturn();
        assertThat(fetched.getResponse().getStatus()).isEqualTo(200);
        assertThat(fetched.getResponse().getHeader("ETag")).isEqualTo("\"0\"");
        assertThat(body(fetched).get("slots")).hasSize(2);
    }

    @Test
    @DisplayName("a slot missing its day, or naming another kind's, is a named 400")
    void scheduleValidated() throws Exception {
        MvcResult noWeekday = createTemplate(customer, """
                [{"kind":"WEEKDAY","productId":"%s","uomId":"%s","quantity":5}]""".formatted(product, baseUom));
        assertThat(noWeekday.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(noWeekday).get("code").stringValue()).isEqualTo("SALES.TEMPLATE_SCHEDULE_INVALID");

        MvcResult dayOnDaily = createTemplate(customer, """
                [{"kind":"DAILY","weekday":3,"productId":"%s","uomId":"%s","quantity":0.5}]""".formatted(product, baseUom));
        assertThat(dayOnDaily.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(dayOnDaily).get("code").stringValue()).isEqualTo("SALES.TEMPLATE_SCHEDULE_INVALID");
    }

    @Test
    @DisplayName("one live template per customer; archiving frees the customer for a new one")
    void oneTemplatePerCustomer() throws Exception {
        JsonNode first = createWeeklyTemplate();
        MvcResult second = createTemplate(customer, slots(slot(2, "1")));
        assertThat(second.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(second).get("code").stringValue()).isEqualTo("SALES.RECURRING_ORDER_TEMPLATE_EXISTS");

        perform(post(TEMPLATES + "/" + id(first) + "/archive")).andReturn();
        assertThat(createTemplate(customer, slots(slot(2, "1"))).getResponse().getStatus()).isEqualTo(201);

        MvcResult list = perform(get(TEMPLATES)
                .param("organizationId", organization.toString())
                .param("customerId", customer.toString())).andReturn();
        assertThat(body(list).get("items")).hasSize(2);
    }

    @Test
    @DisplayName("update requires If-Match; a stale one is refused, a fresh one replaces the slots")
    void updateRequiresIfMatch() throws Exception {
        UUID id = id(createWeeklyTemplate());
        String update = """
                {"startsOn":"2030-01-01","memo":"moved to Tuesday","slots":%s}""".formatted(slots(slot(2, "6")));

        assertThat(perform(put(TEMPLATES + "/" + id).contentType(MediaType.APPLICATION_JSON).content(update))
                .andReturn().getResponse().getStatus()).isEqualTo(428);
        assertThat(perform(put(TEMPLATES + "/" + id).header(HttpHeaders.IF_MATCH, "\"99\"")
                .contentType(MediaType.APPLICATION_JSON).content(update))
                .andReturn().getResponse().getStatus()).isEqualTo(412);

        MvcResult fresh = perform(put(TEMPLATES + "/" + id).header(HttpHeaders.IF_MATCH, "\"0\"")
                .contentType(MediaType.APPLICATION_JSON).content(update)).andReturn();
        assertThat(fresh.getResponse().getStatus()).isEqualTo(200);
        JsonNode updated = body(fresh);
        assertThat(updated.get("slots")).hasSize(1);
        assertThat(updated.get("slots").get(0).get("weekday").intValue()).isEqualTo(2);
        assertThat(updated.get("version").longValue()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales.recurring_order_template_slot WHERE template_id = ?",
                Long.class, id)).as("the old slots are gone, not orphaned").isEqualTo(1);
    }

    @Test
    @DisplayName("pause -> resume works; pausing an already-paused template is refused")
    void pauseAndResumeLifecycle() throws Exception {
        UUID id = id(createWeeklyTemplate());

        MvcResult paused = perform(post(TEMPLATES + "/" + id + "/pause")).andReturn();
        assertThat(body(paused).get("status").stringValue()).isEqualTo("PAUSED");
        assertThat(due(MONDAY)).as("a paused template is never due").isEmpty();

        MvcResult pauseAgain = perform(post(TEMPLATES + "/" + id + "/pause")).andReturn();
        assertThat(pauseAgain.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(pauseAgain).get("code").stringValue()).isEqualTo("SALES.RECURRING_ORDER_TEMPLATE_NOT_ACTIVE");

        MvcResult resumed = perform(post(TEMPLATES + "/" + id + "/resume")).andReturn();
        assertThat(body(resumed).get("status").stringValue()).isEqualTo("ACTIVE");

        MvcResult resumeAgain = perform(post(TEMPLATES + "/" + id + "/resume")).andReturn();
        assertThat(resumeAgain.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(resumeAgain).get("code").stringValue()).isEqualTo("SALES.RECURRING_ORDER_TEMPLATE_NOT_PAUSED");
    }

    @Test
    @DisplayName("archive is terminal: no further edit or re-archive")
    void archiveIsTerminal() throws Exception {
        UUID id = id(createWeeklyTemplate());
        assertThat(body(perform(post(TEMPLATES + "/" + id + "/archive")).andReturn())
                .get("status").stringValue()).isEqualTo("ARCHIVED");

        MvcResult archiveAgain = perform(post(TEMPLATES + "/" + id + "/archive")).andReturn();
        assertThat(archiveAgain.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(archiveAgain).get("code").stringValue()).isEqualTo("SALES.RECURRING_ORDER_TEMPLATE_ARCHIVED");

        MvcResult editAfterArchive = perform(put(TEMPLATES + "/" + id).header(HttpHeaders.IF_MATCH, "\"1\"")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"startsOn":"2030-01-01","slots":%s}""".formatted(slots(slot(1, "9"))))).andReturn();
        assertThat(editAfterArchive.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(editAfterArchive).get("code").stringValue()).isEqualTo("SALES.RECURRING_ORDER_TEMPLATE_ARCHIVED");
    }

    @Test
    @DisplayName("the due list says where to deliver each customer to once an address has a map point, null before (core plan 31)")
    void dueListCarriesTheDeliveryPoint() throws Exception {
        createWeeklyTemplate();
        assertThat(due(MONDAY).get(0).get("deliveryPoint").isNull()).isTrue();

        jdbc.update("""
                INSERT INTO customer.customer_address
                    (customer_id, address_type, is_default, latitude, longitude, point_source, point_set_at)
                VALUES (?, 'SHIPPING', true, 22.3261, 91.8123, 'MAP', now())
                """, customer);

        JsonNode point = due(MONDAY).get(0).get("deliveryPoint");
        assertThat(point.get("latitude").asDecimal()).isEqualByComparingTo("22.3261");
        assertThat(point.get("longitude").asDecimal()).isEqualByComparingTo("91.8123");
    }

    @Test
    @DisplayName("the due list: Monday 5, Thursday 3, Tuesday nothing — each priced for its own day")
    void dueList() throws Exception {
        UUID id = id(createWeeklyTemplate());
        customerPrice("80", "2030-01-01T00:00:00+06");
        customerPrice("88", "2030-01-10T00:00:00+06");

        JsonNode monday = due(MONDAY);
        assertThat(monday).hasSize(1);
        assertThat(monday.get(0).get("templateId").stringValue()).isEqualTo(id.toString());
        assertThat(monday.get(0).get("lines").get(0).get("quantity").asDecimal()).isEqualByComparingTo("5");
        assertThat(monday.get(0).get("lines").get(0).get("suggestedUnitPrice").asDecimal()).isEqualByComparingTo("80");
        assertThat(monday.get(0).get("lines").get(0).get("priceSource").stringValue()).isEqualTo("CUSTOMER");
        assertThat(monday.get(0).get("orderId").isNull()).isTrue();

        JsonNode thursday = due(THURSDAY);
        assertThat(thursday.get(0).get("lines").get(0).get("quantity").asDecimal()).isEqualByComparingTo("3");
        assertThat(thursday.get(0).get("lines").get(0).get("suggestedUnitPrice").asDecimal())
                .as("Thursday's own price, not today's").isEqualByComparingTo("88");

        assertThat(due(TUESDAY)).isEmpty();
    }

    @Test
    @DisplayName("preparing twice — replayed or with a new key — gives the same one unpriced draft")
    void prepareIsOnceOnly() throws Exception {
        UUID id = id(createWeeklyTemplate());
        MvcResult first = prepare("prep-1", MONDAY, id);
        assertThat(first.getResponse().getStatus()).isEqualTo(200);
        JsonNode draft = body(first).get("orders").get(0);
        assertThat(draft.get("status").stringValue()).isEqualTo("DRAFT");
        assertThat(draft.get("scheduledFor").stringValue()).isEqualTo(MONDAY);
        assertThat(draft.get("sourceTemplateId").stringValue()).isEqualTo(id.toString());
        assertThat(draft.get("occurredAt").stringValue()).as("Monday 00:00 in Dhaka").isEqualTo("2030-01-06T18:00:00Z");
        JsonNode line = draft.get("lines").get(0);
        assertThat(line.get("enteredQuantity").asDecimal()).isEqualByComparingTo("5");
        assertThat(line.get("unitPrice").isNull()).as("a draft carries no price").isTrue();
        assertThat(line.get("lineTotal").isNull()).isTrue();

        MvcResult replay = prepare("prep-1", MONDAY, id);
        MvcResult again = prepare("prep-2", MONDAY, id);
        assertThat(body(replay).get("orders").get(0).get("id")).isEqualTo(draft.get("id"));
        assertThat(body(again).get("orders").get(0).get("id")).isEqualTo(draft.get("id"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales.sales_order WHERE source_template_id = ?",
                Long.class, id)).isEqualTo(1);
        assertThat(due(MONDAY).get(0).get("orderId").stringValue()).isEqualTo(draft.get("id").stringValue());
    }

    @Test
    @DisplayName("a template with nothing due that day is a named 409, and no draft is made")
    void notDueIsRefused() throws Exception {
        UUID id = id(createWeeklyTemplate());
        MvcResult tuesday = prepare(UUID.randomUUID().toString(), TUESDAY, id);
        assertThat(tuesday.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(tuesday).get("code").stringValue()).isEqualTo("SALES.RECURRING_ORDER_TEMPLATE_NOT_DUE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales.sales_order WHERE source_template_id = ?",
                Long.class, id)).isZero();
    }

    @Test
    @DisplayName("confirming prices the draft at the delivery date's customer price, not the day it was made")
    void confirmPricesAtDeliveryDate() throws Exception {
        UUID id = id(createWeeklyTemplate());
        customerPrice("80", "2030-01-01T00:00:00+06");
        UUID orderId = id(prepareMonday(id));
        // Set after the draft was made, effective Monday 00:00 — the delivery date's price.
        customerPrice("85", "2030-01-07T00:00:00+06");
        customerPrice("90", "2030-01-08T00:00:00+06");

        MvcResult confirmed = confirm(orderId);
        assertThat(confirmed.getResponse().getStatus()).isEqualTo(200);
        JsonNode line = body(confirmed).get("lines").get(0);
        assertThat(line.get("enteredUnitPrice").asDecimal()).isEqualByComparingTo("85");
        assertThat(line.get("lineTotal").asDecimal()).isEqualByComparingTo("425");
        assertThat(jdbc.queryForObject("""
                SELECT quantity_reserved FROM inventory.stock_balance WHERE location_id = ? AND product_id = ?
                """, java.math.BigDecimal.class, location, product)).isEqualByComparingTo("5");
    }

    @Test
    @DisplayName("a price staff type on the draft wins; once confirmed it cannot be changed")
    void staffPriceWins() throws Exception {
        UUID id = id(createWeeklyTemplate());
        customerPrice("80", "2030-01-01T00:00:00+06");
        JsonNode draft = prepareMonday(id);
        UUID orderId = id(draft);
        UUID lineId = id(draft.get("lines").get(0));

        MvcResult priced = perform(put("/api/v1/sales-orders/" + orderId + "/lines/" + lineId + "/price")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("{\"unitPrice\":83}")).andReturn();
        assertThat(priced.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(priced).get("lines").get(0).get("lineTotal").asDecimal()).isEqualByComparingTo("415");

        JsonNode confirmed = body(confirm(orderId));
        assertThat(confirmed.get("lines").get(0).get("enteredUnitPrice").asDecimal()).isEqualByComparingTo("83");

        MvcResult afterConfirm = perform(put("/api/v1/sales-orders/" + orderId + "/lines/" + lineId + "/price")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("{\"unitPrice\":70}")).andReturn();
        assertThat(afterConfirm.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(afterConfirm).get("code").stringValue()).isEqualTo("SALES.SALES_ORDER_NOT_DRAFT");
    }

    @Test
    @DisplayName("no customer or catalog price: confirming is a named 400, and the draft stays a draft")
    void noPriceAnywhere() throws Exception {
        UUID orderId = id(prepareMonday(id(createWeeklyTemplate())));
        MvcResult refused = confirm(orderId);
        assertThat(refused.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(refused).get("code").stringValue()).isEqualTo("SALES.PRICE_REQUIRED");
        assertThat(jdbc.queryForObject("SELECT status FROM sales.sales_order WHERE id = ?", String.class, orderId))
                .isEqualTo("DRAFT");
        assertThat(jdbc.queryForObject("SELECT unit_price FROM sales.sales_order_line WHERE sales_order_id = ?",
                java.math.BigDecimal.class, orderId)).as("nothing half-priced is left behind").isNull();
    }

    @Test
    @DisplayName("a cancelled draft no longer counts: preparing the date again makes a new one")
    void cancelledDraftCanBePreparedAgain() throws Exception {
        UUID id = id(createWeeklyTemplate());
        UUID first = id(prepareMonday(id));
        perform(post("/api/v1/sales-orders/" + first + "/cancel")
                .header("Idempotency-Key", UUID.randomUUID().toString())).andReturn();

        UUID second = id(prepareMonday(id));
        assertThat(second).isNotEqualTo(first);
        assertThat(due(MONDAY).get(0).get("orderId").stringValue()).isEqualTo(second.toString());
    }

    @Test
    @DisplayName("a nonexistent template id is 404, not some other status")
    void nonexistentTemplateIs404() throws Exception {
        MvcResult fake = perform(get(TEMPLATES + "/" + UUID.randomUUID())).andReturn();
        assertThat(fake.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(fake).get("code").stringValue()).isEqualTo("SALES.RECURRING_ORDER_TEMPLATE_NOT_FOUND");
    }

    @Test
    @DisplayName("an edit of the slots alone still moves the version: a second edit from the same stale "
            + "ETag is refused, never a silent overwrite (module-auditor)")
    void slotsOnlyEditMovesTheVersion() throws Exception {
        UUID id = id(createWeeklyTemplate());
        String sameHeaderNewSlots = """
                {"startsOn":"2030-01-01","memo":"usual milk","slots":%s}""";

        MvcResult first = perform(put(TEMPLATES + "/" + id).header(HttpHeaders.IF_MATCH, "\"0\"")
                .contentType(MediaType.APPLICATION_JSON)
                .content(sameHeaderNewSlots.formatted(slots(slot(2, "6"))))).andReturn();
        assertThat(first.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(first).get("version").longValue()).isEqualTo(1);
        assertThat(first.getResponse().getHeader("ETag")).isEqualTo("\"1\"");

        MvcResult stale = perform(put(TEMPLATES + "/" + id).header(HttpHeaders.IF_MATCH, "\"0\"")
                .contentType(MediaType.APPLICATION_JSON)
                .content(sameHeaderNewSlots.formatted(slots(slot(3, "7"))))).andReturn();
        assertThat(stale.getResponse().getStatus()).isEqualTo(412);
        assertThat(body(perform(get(TEMPLATES + "/" + id)).andReturn()).get("slots").get(0).get("weekday").intValue())
                .as("the first edit stands").isEqualTo(2);
    }

    @Test
    @DisplayName("the due list across customers: each appears on its own days, in one list")
    void dueListAcrossCustomers() throws Exception {
        createWeeklyTemplate();
        UUID daily = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Tea stall') RETURNING id
                """, UUID.class, organization, unique("CUST"));
        MvcResult created = createTemplate(daily, """
                [{"kind":"DAILY","productId":"%s","uomId":"%s","quantity":0.5}]""".formatted(product, baseUom));
        assertThat(created.getResponse().getStatus()).isEqualTo(201);

        JsonNode monday = due(MONDAY);
        assertThat(monday).hasSize(2);
        assertThat(List.of(monday.get(0).get("customerId").stringValue(), monday.get(1).get("customerId").stringValue()))
                .containsExactlyInAnyOrder(customer.toString(), daily.toString());
        JsonNode tuesday = due(TUESDAY);
        assertThat(tuesday).hasSize(1);
        assertThat(tuesday.get(0).get("customerId").stringValue()).isEqualTo(daily.toString());
        assertThat(tuesday.get(0).get("lines").get(0).get("quantity").asDecimal()).isEqualByComparingTo("0.5");

        // Both prepared in one call, answered in the order asked.
        UUID weeklyTemplate = UUID.fromString(monday.get(customer.toString().equals(
                monday.get(0).get("customerId").stringValue()) ? 0 : 1).get("templateId").stringValue());
        UUID dailyTemplate = UUID.fromString(tuesday.get(0).get("templateId").stringValue());
        JsonNode orders = body(prepare(UUID.randomUUID().toString(), MONDAY, dailyTemplate, weeklyTemplate)).get("orders");
        assertThat(orders.get(0).get("customerId").stringValue()).isEqualTo(daily.toString());
        assertThat(orders.get(1).get("customerId").stringValue()).isEqualTo(customer.toString());
    }

    @Test
    @DisplayName("SELL at one location does not prepare drafts for another location's customer (rule 12)")
    void prepareNeedsSellAtTheTemplatesLocation() throws Exception {
        UUID id = id(createWeeklyTemplate());
        UUID otherLocation = TestIdentities.locationOf(jdbc, "STORE", organization, unique("BR"), "StockLocation", null, false);
        UUID clerk = TestIdentities.account(jdbc, "stockLocationclerk", organization);
        TestIdentities.assign(jdbc, clerk, TestIdentities.role(jdbc, "DRD", "Reader", organization, "SALES.READ"),
                "ORGANIZATION", organization);
        TestIdentities.assign(jdbc, clerk, TestIdentities.role(jdbc, "DSL", "StockLocation seller", organization, "SALES.SELL"),
                "LOCATION", otherLocation);

        MvcResult refused = mvc.perform(post(TEMPLATES + "/due/drafts")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.issue(PrincipalType.STAFF, clerk))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"date\":\"" + MONDAY + "\",\"templateIds\":[\"" + id + "\"]}")).andReturn();
        assertThat(refused.getResponse().getStatus()).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales.sales_order WHERE source_template_id = ?",
                Long.class, id)).isZero();
    }

    @Test
    @DisplayName("pricing a line of another organization's draft is the same 404 as a draft that does not exist")
    void priceLineOutOfScopeIsNotFound() throws Exception {
        JsonNode draft = prepareMonday(id(createWeeklyTemplate()));
        UUID elsewhere = TestIdentities.organization(jdbc, "ELS");
        UUID outsider = TestIdentities.account(jdbc, "outsider", elsewhere);
        TestIdentities.assign(jdbc, outsider, TestIdentities.role(jdbc, "OSL", "Seller", elsewhere,
                "SALES.READ", "SALES.SELL"), "ORGANIZATION", elsewhere);
        String outsiderBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, outsider);
        String lineId = draft.get("lines").get(0).get("id").stringValue();

        MvcResult foreign = mvc.perform(put("/api/v1/sales-orders/" + draft.get("id").stringValue()
                        + "/lines/" + lineId + "/price").header(HttpHeaders.AUTHORIZATION, outsiderBearer)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("{\"unitPrice\":1}")).andReturn();
        MvcResult nonexistent = perform(put("/api/v1/sales-orders/" + UUID.randomUUID() + "/lines/" + lineId + "/price")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("{\"unitPrice\":1}")).andReturn();
        assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(foreign).get("code").stringValue()).isEqualTo(body(nonexistent).get("code").stringValue())
                .isEqualTo("SALES.SALES_ORDER_NOT_FOUND");
        assertThat(jdbc.queryForObject("SELECT unit_price FROM sales.sales_order_line WHERE id = ?::uuid",
                java.math.BigDecimal.class, lineId)).isNull();
    }

    @Test
    @DisplayName("two overlapping prepares queue on the templates, never deadlock on the order-number "
            + "lock (module-auditor: [A,B] and [B] deadlocked while A's batch waited for a number)")
    void overlappingPreparesDoNotDeadlock() throws Exception {
        UUID first = id(createWeeklyTemplate());
        UUID otherCustomer = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop B') RETURNING id
                """, UUID.class, organization, unique("CUST"));
        UUID second = id(body(createTemplate(otherCustomer, slots(slot(1, "2")))));
        // The batch [A, B] locks A then B; the lone call names whichever it locks last.
        UUID lockedLast = first.compareTo(second) > 0 ? first : second;
        jdbc.update("""
                INSERT INTO platform.document_sequence (scope_id, series, period_key, prefix)
                VALUES (?, 'SALES_ORDER', 'ALL', 'SO-') ON CONFLICT DO NOTHING
                """, organization);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection holder = dataSource.getConnection()) {
            holder.setAutoCommit(false);
            try (PreparedStatement hold = holder.prepareStatement("""
                    SELECT 1 FROM platform.document_sequence
                    WHERE scope_id = ? AND series = 'SALES_ORDER' AND period_key = 'ALL' FOR UPDATE""")) {
                hold.setObject(1, organization);
                hold.executeQuery();
            }
            Future<MvcResult> batch = pool.submit(() -> prepare(UUID.randomUUID().toString(), MONDAY, first, second));
            awaitWaitersOn("document_sequence", 1);
            Future<MvcResult> lone = pool.submit(() -> prepare(UUID.randomUUID().toString(), MONDAY, lockedLast));
            awaitWaitersOn("recurring_order_template", 1);
            holder.commit();

            MvcResult batchResult = batch.get(20, TimeUnit.SECONDS);
            MvcResult loneResult = lone.get(20, TimeUnit.SECONDS);
            assertThat(batchResult.getResponse().getStatus()).as(batchResult.getResponse().getContentAsString())
                    .isEqualTo(200);
            assertThat(loneResult.getResponse().getStatus()).as(loneResult.getResponse().getContentAsString())
                    .isEqualTo(200);
            assertThat(body(loneResult).get("orders").get(0).get("id")).as("the lone call found the batch's draft")
                    .isIn(body(batchResult).get("orders").get(0).get("id"), body(batchResult).get("orders").get(1).get("id"));
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM sales.sales_order WHERE source_template_id IN (?, ?)
                    """, Long.class, first, second)).isEqualTo(2);
        } finally {
            pool.shutdownNow();
        }
    }

    /** Blocks until {@code count} sessions are waiting on a row lock of a query touching {@code table}. */
    private void awaitWaitersOn(String table, int count) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            Integer waiting = jdbc.queryForObject("""
                    SELECT count(*) FROM pg_stat_activity
                    WHERE wait_event_type = 'Lock' AND query ILIKE ?
                    """, Integer.class, "%" + table + "%");
            if (waiting != null && waiting >= count) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("no session came to wait on " + table);
    }

    @Test
    @DisplayName("a slot in an archived unit is a named 409 when typed, not a failure on the morning it falls due")
    void archivedUnitSlotIsRefused() throws Exception {
        UUID crate = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name, status) VALUES (?, 'Crate', 'ARCHIVED') RETURNING id
                """, UUID.class, unique("CR"));
        MvcResult refused = createTemplate(customer, """
                [{"kind":"DAILY","productId":"%s","uomId":"%s","quantity":1}]""".formatted(product, crate));
        assertThat(refused.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(refused).get("code").stringValue()).isEqualTo("SALES.UOM_INACTIVE");
    }
}
