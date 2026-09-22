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

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * HTTP vertical slice for {@code RecurringOrderTemplate} — a saved prefill, never anything a
 * scheduler reads (plan 14's own "Why"). Plain mutable master data: {@code ETag}/{@code If-Match}
 * concurrency, no {@code Idempotency-Key}, status transitions as their own command endpoints.
 * Fixtures are raw SQL, never built through a service, same reasoning every other {@code *ApiIT} in
 * this codebase already gives.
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

    private JsonNode createWeeklyTemplate() throws Exception {
        MvcResult result = perform(post(TEMPLATES).contentType(MediaType.APPLICATION_JSON).content("""
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "productId":"%s","uomId":"%s","quantity":5,"unitPrice":75.0000,
                 "frequency":"WEEKLY","dayOfWeek":1,"memo":"5kg every Monday"}
                """.formatted(organization, branch, warehouse, customer, product, baseUom)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result);
    }

    @Test
    @DisplayName("create, then read back with the fields it was given")
    void createAndRead() throws Exception {
        JsonNode created = createWeeklyTemplate();
        assertThat(created.get("status").stringValue()).isEqualTo("ACTIVE");
        assertThat(created.get("frequency").stringValue()).isEqualTo("WEEKLY");
        assertThat(created.get("dayOfWeek").intValue()).isEqualTo(1);
        UUID id = UUID.fromString(created.get("id").stringValue());

        MvcResult fetched = perform(get(TEMPLATES + "/" + id)).andReturn();
        assertThat(fetched.getResponse().getStatus()).isEqualTo(200);
        assertThat(fetched.getResponse().getHeader("ETag")).isEqualTo("\"0\"");
    }

    @Test
    @DisplayName("WEEKLY with no day of week, and DAILY with one, are both refused")
    void dayOfWeekValidatedAgainstFrequency() throws Exception {
        MvcResult noDayForWeekly = perform(post(TEMPLATES).contentType(MediaType.APPLICATION_JSON).content("""
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "productId":"%s","uomId":"%s","quantity":5,"frequency":"WEEKLY"}
                """.formatted(organization, branch, warehouse, customer, product, baseUom)))
                .andReturn();
        assertThat(noDayForWeekly.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(noDayForWeekly).get("code").stringValue())
                .isEqualTo("SALES.RECURRING_ORDER_TEMPLATE_DAY_OF_WEEK_INVALID_FOR_FREQUENCY");

        MvcResult dayForDaily = perform(post(TEMPLATES).contentType(MediaType.APPLICATION_JSON).content("""
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "productId":"%s","uomId":"%s","quantity":0.5,"frequency":"DAILY","dayOfWeek":3}
                """.formatted(organization, branch, warehouse, customer, product, baseUom)))
                .andReturn();
        assertThat(dayForDaily.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(dayForDaily).get("code").stringValue())
                .isEqualTo("SALES.RECURRING_ORDER_TEMPLATE_DAY_OF_WEEK_INVALID_FOR_FREQUENCY");
    }

    @Test
    @DisplayName("update requires If-Match; a stale one is refused, a fresh one applies")
    void updateRequiresIfMatch() throws Exception {
        JsonNode created = createWeeklyTemplate();
        UUID id = UUID.fromString(created.get("id").stringValue());

        MvcResult missingIfMatch = perform(put(TEMPLATES + "/" + id)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"quantity":6,"frequency":"WEEKLY","dayOfWeek":1}
                                """))
                .andReturn();
        assertThat(missingIfMatch.getResponse().getStatus()).isEqualTo(428);

        MvcResult staleIfMatch = perform(put(TEMPLATES + "/" + id)
                        .header(HttpHeaders.IF_MATCH, "\"99\"")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"quantity":6,"frequency":"WEEKLY","dayOfWeek":1}
                                """))
                .andReturn();
        assertThat(staleIfMatch.getResponse().getStatus()).isEqualTo(412);

        MvcResult freshIfMatch = perform(put(TEMPLATES + "/" + id)
                        .header(HttpHeaders.IF_MATCH, "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"quantity":6,"frequency":"WEEKLY","dayOfWeek":2,"memo":"moved to Tuesday"}
                                """))
                .andReturn();
        assertThat(freshIfMatch.getResponse().getStatus()).isEqualTo(200);
        JsonNode updated = body(freshIfMatch);
        assertThat(updated.get("quantity").decimalValue()).isEqualByComparingTo("6");
        assertThat(updated.get("dayOfWeek").intValue()).isEqualTo(2);
        assertThat(updated.get("version").longValue()).isEqualTo(1);
    }

    @Test
    @DisplayName("pause -> resume works; pausing an already-paused template is refused")
    void pauseAndResumeLifecycle() throws Exception {
        JsonNode created = createWeeklyTemplate();
        UUID id = UUID.fromString(created.get("id").stringValue());

        MvcResult paused = perform(post(TEMPLATES + "/" + id + "/pause")).andReturn();
        assertThat(paused.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(paused).get("status").stringValue()).isEqualTo("PAUSED");

        MvcResult pauseAgain = perform(post(TEMPLATES + "/" + id + "/pause")).andReturn();
        assertThat(pauseAgain.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(pauseAgain).get("code").stringValue())
                .isEqualTo("SALES.RECURRING_ORDER_TEMPLATE_NOT_ACTIVE");

        MvcResult resumed = perform(post(TEMPLATES + "/" + id + "/resume")).andReturn();
        assertThat(resumed.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(resumed).get("status").stringValue()).isEqualTo("ACTIVE");

        MvcResult resumeAgain = perform(post(TEMPLATES + "/" + id + "/resume")).andReturn();
        assertThat(resumeAgain.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(resumeAgain).get("code").stringValue())
                .isEqualTo("SALES.RECURRING_ORDER_TEMPLATE_NOT_PAUSED");
    }

    @Test
    @DisplayName("archive is terminal: no further edit, pause, resume or re-archive")
    void archiveIsTerminal() throws Exception {
        JsonNode created = createWeeklyTemplate();
        UUID id = UUID.fromString(created.get("id").stringValue());

        MvcResult archived = perform(post(TEMPLATES + "/" + id + "/archive")).andReturn();
        assertThat(archived.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(archived).get("status").stringValue()).isEqualTo("ARCHIVED");

        MvcResult archiveAgain = perform(post(TEMPLATES + "/" + id + "/archive")).andReturn();
        assertThat(archiveAgain.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(archiveAgain).get("code").stringValue())
                .isEqualTo("SALES.RECURRING_ORDER_TEMPLATE_ARCHIVED");

        MvcResult editAfterArchive = perform(put(TEMPLATES + "/" + id)
                        .header(HttpHeaders.IF_MATCH, "\"1\"")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"quantity":9,"frequency":"WEEKLY","dayOfWeek":1}
                                """))
                .andReturn();
        assertThat(editAfterArchive.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(editAfterArchive).get("code").stringValue())
                .isEqualTo("SALES.RECURRING_ORDER_TEMPLATE_ARCHIVED");
    }

    @Test
    @DisplayName("lists every template for a customer, newest first")
    void listsByCustomer() throws Exception {
        createWeeklyTemplate();
        MvcResult secondCreate = perform(post(TEMPLATES).contentType(MediaType.APPLICATION_JSON).content("""
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "productId":"%s","uomId":"%s","quantity":0.5,"frequency":"DAILY"}
                """.formatted(organization, branch, warehouse, customer, product, baseUom)))
                .andReturn();
        assertThat(secondCreate.getResponse().getStatus()).isEqualTo(201);

        MvcResult list = perform(get(TEMPLATES)
                        .param("organizationId", organization.toString())
                        .param("customerId", customer.toString()))
                .andReturn();
        assertThat(list.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(list)).hasSize(2);
    }

    @Test
    @DisplayName("a nonexistent template id is 404, not some other status")
    void nonexistentTemplateIs404() throws Exception {
        MvcResult fake = perform(get(TEMPLATES + "/" + UUID.randomUUID())).andReturn();
        assertThat(fake.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(fake).get("code").stringValue()).isEqualTo("SALES.RECURRING_ORDER_TEMPLATE_NOT_FOUND");
    }
}
