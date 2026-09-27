package com.oakebase.accounting;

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

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** HTTP vertical slice for the fiscal calendar. Conventions as in {@code AccountingApiIT}. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("accounting API — fiscal calendar")
class AccountingCalendarIT extends AbstractIntegrationTest {

    private static final String YEARS = "/api/v1/fiscal-years";
    private static final String PERIODS = "/api/v1/fiscal-periods";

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

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void setUp() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Calendar Co') RETURNING id
                """, UUID.class, unique("CA"));
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
    }

    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer));
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode createYear(String bodyJson) throws Exception {
        MvcResult result = perform(post(YEARS)
                        .contentType(MediaType.APPLICATION_JSON).content(bodyJson))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result);
    }

    @Test
    @DisplayName("creating a year with an explicit start generates twelve contiguous open periods")
    void createGeneratesTwelvePeriods() throws Exception {
        JsonNode year = createYear("""
                {"organizationId":"%s","startsOn":"2026-07-01"}
                """.formatted(organization));

        assertThat(year.get("label").stringValue()).isEqualTo("2026-2027");
        assertThat(year.get("startsOn").stringValue()).isEqualTo("2026-07-01");
        assertThat(year.get("endsOn").stringValue()).isEqualTo("2027-06-30");
        assertThat(year.get("status").stringValue()).isEqualTo("OPEN");

        JsonNode periods = year.get("periods");
        assertThat(periods).hasSize(12);
        assertThat(periods.get(0).get("periodNo").intValue()).isEqualTo(1);
        assertThat(periods.get(0).get("startsOn").stringValue()).isEqualTo("2026-07-01");
        assertThat(periods.get(0).get("endsOn").stringValue()).isEqualTo("2026-07-31");
        assertThat(periods.get(11).get("endsOn").stringValue()).isEqualTo("2027-06-30");
        periods.forEach(p -> {
            assertThat(p.get("status").stringValue()).isEqualTo("OPEN");
            assertThat(p.get("closedAt").isNull()).isTrue();
        });
    }

    @Test
    @DisplayName("omitting the start takes the organization's fiscal start month (July), first of month")
    void createDefaultsFromOrganizationStartMonth() throws Exception {
        JsonNode year = createYear("""
                {"organizationId":"%s"}
                """.formatted(organization));

        LocalDate startsOn = LocalDate.parse(year.get("startsOn").stringValue());
        assertThat(startsOn.getMonthValue()).isEqualTo(7);
        assertThat(startsOn.getDayOfMonth()).isEqualTo(1);
        assertThat(LocalDate.parse(year.get("endsOn").stringValue()))
                .isEqualTo(startsOn.plusYears(1).minusDays(1));
        assertThat(year.get("periods")).hasSize(12);
    }

    @Test
    @DisplayName("list and get return the year with its periods and an ETag")
    void listAndGet() throws Exception {
        String id = createYear("""
                {"organizationId":"%s","startsOn":"2026-07-01"}
                """.formatted(organization)).get("id").stringValue();

        String list = perform(get(YEARS).param("organizationId", organization.toString()))
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(list)).hasSize(1);

        MvcResult got = perform(get(YEARS + "/" + id)).andReturn();
        assertThat(got.getResponse().getStatus()).isEqualTo(200);
        assertThat(got.getResponse().getHeader("ETag")).isNotBlank();
        assertThat(body(got).get("periods")).hasSize(12);
    }

    @Test
    @DisplayName("a period closes, refuses a second close, reopens, refuses a second reopen")
    void closeThenReopenPeriod() throws Exception {
        JsonNode year = createYear("""
                {"organizationId":"%s","startsOn":"2026-07-01"}
                """.formatted(organization));
        String periodId = year.get("periods").get(2).get("id").stringValue();

        MvcResult closed = perform(post(PERIODS + "/" + periodId + "/close")).andReturn();
        assertThat(closed.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(closed).get("status").stringValue()).isEqualTo("CLOSED");
        assertThat(body(closed).get("closedAt").isNull()).isFalse();

        MvcResult closedAgain = perform(post(PERIODS + "/" + periodId + "/close")).andReturn();
        assertThat(closedAgain.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(closedAgain).get("code").stringValue())
                .isEqualTo("ACCOUNTING.PERIOD_ALREADY_CLOSED");

        MvcResult reopened = perform(post(PERIODS + "/" + periodId + "/reopen")).andReturn();
        assertThat(reopened.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(reopened).get("status").stringValue()).isEqualTo("OPEN");
        assertThat(body(reopened).get("closedAt").isNull()).isTrue();

        MvcResult reopenedAgain = perform(post(PERIODS + "/" + periodId + "/reopen")).andReturn();
        assertThat(reopenedAgain.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(reopenedAgain).get("code").stringValue())
                .isEqualTo("ACCOUNTING.PERIOD_ALREADY_OPEN");
    }

    @Test
    @DisplayName("a second year overlapping the first is refused")
    void overlappingYearRejected() throws Exception {
        createYear("""
                {"organizationId":"%s","startsOn":"2026-07-01"}
                """.formatted(organization));

        MvcResult result = perform(post(YEARS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","startsOn":"2027-01-01"}
                                """.formatted(organization)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(result).get("code").stringValue()).isEqualTo("ACCOUNTING.FISCAL_YEAR_OVERLAPS");
    }

    @Test
    @DisplayName("a non-contiguous later year is allowed")
    void adjacentYearAllowed() throws Exception {
        createYear("""
                {"organizationId":"%s","startsOn":"2026-07-01"}
                """.formatted(organization));
        createYear("""
                {"organizationId":"%s","startsOn":"2027-07-01"}
                """.formatted(organization));

        String list = perform(get(YEARS).param("organizationId", organization.toString()))
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(list)).hasSize(2);
    }

    @Test
    @DisplayName("an unknown year id is 404; an unknown period id is 404")
    void unknownIdsAre404() throws Exception {
        MvcResult year = perform(get(YEARS + "/" + UUID.randomUUID())).andReturn();
        assertThat(year.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(year).get("code").stringValue()).isEqualTo("ACCOUNTING.FISCAL_YEAR_NOT_FOUND");

        MvcResult period = perform(post(PERIODS + "/" + UUID.randomUUID() + "/close")).andReturn();
        assertThat(period.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(period).get("code").stringValue())
                .isEqualTo("ACCOUNTING.FISCAL_PERIOD_NOT_FOUND");
    }
}
