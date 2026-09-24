package com.oakebase.sales;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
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

import java.util.List;

import java.util.UUID;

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

    private String bearer;
    private UUID organization;
    private UUID branch;
    private UUID warehouse;
    private UUID baseUom;
    private UUID product;
    private UUID customer;

    private static String unique(String prefix) {
        return prefix + (System.nanoTime() % 1000000);
    }

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Dairy Co') RETURNING id
                """, UUID.class, unique("RT"));
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));

        branch = jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, 'HQ')
                RETURNING id
                """, UUID.class, organization, unique("BR"));

        warehouse = jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name) VALUES (?, ?, 'Main')
                RETURNING id
                """, UUID.class, organization, unique("WH"));

        baseUom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id
                """, UUID.class, unique("L"));

        product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, organization, unique("MILK"), baseUom);

        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, quantity_on_hand)
                VALUES (?, ?, 1000)
                """, warehouse, product);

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
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "startsOn":"2030-01-01","memo":"usual milk","slots":%s}
                """.formatted(organization, branch, warehouse, customerId, slotsJson))).andReturn();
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
        assertThat(body(list)).hasSize(2);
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
    @DisplayName("the due list: Monday 5, Thursday 3, Tuesday nothing — each priced for its own day")
    void dueList() throws Exception {
        UUID id = id(createWeeklyTemplate());
        customerPrice("80", "2030-01-01T00:00:00+06");
        customerPrice("88", "2030-01-10T00:00:00+06");

        JsonNode monday = due(MONDAY);
        assertThat(monday).hasSize(1);
        assertThat(monday.get(0).get("templateId").stringValue()).isEqualTo(id.toString());
        assertThat(monday.get(0).get("lines").get(0).get("quantity").decimalValue()).isEqualByComparingTo("5");
        assertThat(monday.get(0).get("lines").get(0).get("suggestedUnitPrice").decimalValue()).isEqualByComparingTo("80");
        assertThat(monday.get(0).get("lines").get(0).get("priceSource").stringValue()).isEqualTo("CUSTOMER");
        assertThat(monday.get(0).get("orderId").isNull()).isTrue();

        JsonNode thursday = due(THURSDAY);
        assertThat(thursday.get(0).get("lines").get(0).get("quantity").decimalValue()).isEqualByComparingTo("3");
        assertThat(thursday.get(0).get("lines").get(0).get("suggestedUnitPrice").decimalValue())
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
        assertThat(line.get("enteredQuantity").decimalValue()).isEqualByComparingTo("5");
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
        assertThat(line.get("enteredUnitPrice").decimalValue()).isEqualByComparingTo("85");
        assertThat(line.get("lineTotal").decimalValue()).isEqualByComparingTo("425");
        assertThat(jdbc.queryForObject("""
                SELECT quantity_reserved FROM inventory.stock_balance WHERE warehouse_id = ? AND product_id = ?
                """, java.math.BigDecimal.class, warehouse, product)).isEqualByComparingTo("5");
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
        assertThat(body(priced).get("lines").get(0).get("lineTotal").decimalValue()).isEqualByComparingTo("415");

        JsonNode confirmed = body(confirm(orderId));
        assertThat(confirmed.get("lines").get(0).get("enteredUnitPrice").decimalValue()).isEqualByComparingTo("83");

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
}
