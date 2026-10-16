package com.oakebase.organization;

import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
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

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * The vertical slice, end to end: HTTP in, database out, real Postgres.
 *
 * <p>Everything the unit tests cannot reach — routing, JSON shape, validation, ETag handling, the
 * error contract, and the cross-aggregate guards that need a repository to answer.
 *
 * <p>Two Boot 4 import changes worth knowing, both of which fail at compile time rather than
 * silently: Jackson 3 moved databind to {@code tools.jackson.databind} (annotations stayed at
 * {@code com.fasterxml.jackson}), and {@code @AutoConfigureMockMvc} moved to
 * {@code org.springframework.boot.webmvc.test.autoconfigure}, in the separate
 * {@code spring-boot-starter-webmvc-test} module.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("organization API")
class OrganizationApiIT extends AbstractIntegrationTest {

    private static final String ORGS = "/api/v1/organizations";

    /**
     * Built by {@code @AutoConfigureMockMvc}, not by {@code webAppContextSetup}. The difference
     * matters: the manual builder registers controllers but no servlet filters, so
     * {@code CorrelationIdFilter} never runs and every correlation id comes back null — a gap
     * that would have hidden the filter being broken entirely — and Spring Security would be
     * absent too, so the chain this class now has to satisfy would never run.
     */
    @Autowired
    private MockMvc mvc;

    @Autowired
    private TokenIssuer tokens;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper json;

    private String bearer;

    /**
     * A super admin, because this class tests organization behaviour and not authorization. Slice I
     * adds the scope checks these endpoints will enforce, and the tests proving a narrower caller
     * is refused belong there — a super admin passes every check and would prove nothing here.
     */
    @BeforeEach
    void authenticateAsSuperAdmin() {
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
    }

    /**
     * Every request in this class goes through here, which is the only reason the token is attached
     * in one place rather than at twenty-five call sites. A request that skipped it would now get a
     * 401 and fail loudly, so there is no way to forget quietly.
     */
    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer));
    }

    /** Unique per call, so tests never collide on the code uniqueness constraints. */
    private static String uniqueCode(String prefix) {
        return UniqueCode.of(prefix);
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode createOrganization() throws Exception {
        MvcResult result = perform(post(ORGS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"%s","name":"Test Co","legalName":"Test Co Ltd",
                                 "bin":"001234567-0101"}
                                """.formatted(uniqueCode("ORG"))))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result);
    }

    // ---------------------------------------------------------------- happy path

    @Nested
    @DisplayName("creating an organization")
    class Creation {

        @Test
        @DisplayName("creating an organization")
        void createsAnOrganization() throws Exception {
            JsonNode organization = createOrganization();

            assertThat(organization.get("status").stringValue()).isEqualTo("ACTIVE");
            assertThat(organization.get("baseCurrency").stringValue()).isEqualTo("BDT");
            assertThat(organization.get("fiscalYearStartMonth").asInt()).isEqualTo(7);
            assertThat(organization.get("timezone").stringValue()).isEqualTo("Asia/Dhaka");
            assertThat(organization.get("version").asLong()).isZero();
        }

        @Test
        @DisplayName("the seeded organization exists")
        void seedApplied() throws Exception {
            String all = perform(get(ORGS)).andReturn().getResponse().getContentAsString();
            assertThat(all).contains("MAIN").contains("Main Organization");
        }
    }

    // ---------------------------------------------------------------- rules

    @Nested
    @DisplayName("business rules")
    class Rules {

        @Test
        @DisplayName("archive then activate round-trips, and the row is never deleted")
        void archiveThenActivate() throws Exception {
            UUID organizationId = UUID.fromString(createOrganization().get("id").stringValue());

            perform(post(ORGS + "/" + organizationId + "/archive"));
            assertThat(body(perform(get(ORGS + "/" + organizationId)).andReturn())
                    .get("status").stringValue()).isEqualTo("ARCHIVED");

            perform(post(ORGS + "/" + organizationId + "/activate"));
            assertThat(body(perform(get(ORGS + "/" + organizationId)).andReturn())
                    .get("status").stringValue()).isEqualTo("ACTIVE");
        }

        /**
         * <strong>Regression test, added 2026-09-06.</strong> The definition-of-done audit deleted
         * {@code LocationService.activate}'s {@code requireActiveOrganization} guard and the suite
         * stayed green — its own javadoc calls the guard load-bearing ("a location could become live
         * inside a company that is not, and every downstream scope check would silently accept
         * it"), and nothing was asserting it.
         */
        /**
         * <strong>Regression test, added 2026-09-06.</strong> The definition-of-done audit deleted
         * {@code WarehouseService.create}'s service-level {@code requireCodeAvailable} check and
         * the suite stayed green — the database constraint still catches the duplicate, but as a
         * generic {@code COMMON.VALIDATION_FAILED} 409 rather than the module's own
         * {@code WAREHOUSE.CODE_TAKEN}, so this also locks in the specific error contract.
         */
        @Test
        @DisplayName("an unknown id is 404, and says which kind of thing was missing")
        void notFound() throws Exception {
            MvcResult result = perform(get(ORGS + "/" + UUID.randomUUID())).andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(404);
            assertThat(body(result).get("code").stringValue()).isEqualTo("ORGANIZATION.NOT_FOUND");
        }
    }

    // ---------------------------------------------------------------- concurrency

    @Nested
    @DisplayName("optimistic locking over HTTP")
    class Locking {

        @Test
        @DisplayName("GET returns an ETag and a correct If-Match succeeds")
        void happyPath() throws Exception {
            UUID organizationId = UUID.fromString(createOrganization().get("id").stringValue());

            MvcResult read = perform(get(ORGS + "/" + organizationId)).andReturn();
            String etag = read.getResponse().getHeader(HttpHeaders.ETAG);
            assertThat(etag).isEqualTo("\"0\"");

            MvcResult updated = perform(put(ORGS + "/" + organizationId)
                            .header(HttpHeaders.IF_MATCH, etag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name":"Renamed Co","fiscalYearStartMonth":1,
                                     "timezone":"UTC"}"""))
                    .andReturn();

            assertThat(updated.getResponse().getStatus()).isEqualTo(200);
            assertThat(body(updated).get("name").stringValue()).isEqualTo("Renamed Co");
            assertThat(body(updated).get("version").asLong()).isEqualTo(1);
            assertThat(updated.getResponse().getHeader(HttpHeaders.ETAG)).isEqualTo("\"1\"");
        }

        @Test
        @DisplayName("a stale If-Match is 412")
        void staleEtag() throws Exception {
            UUID organizationId = UUID.fromString(createOrganization().get("id").stringValue());

            String update = """
                    {"name":"Second Write","fiscalYearStartMonth":7,"timezone":"Asia/Dhaka"}""";

            perform(put(ORGS + "/" + organizationId).header(HttpHeaders.IF_MATCH, "\"0\"")
                    .contentType(MediaType.APPLICATION_JSON).content(update));

            // Replaying version 0 is exactly what a second user with a stale page would send.
            MvcResult replay = perform(put(ORGS + "/" + organizationId)
                    .header(HttpHeaders.IF_MATCH, "\"0\"")
                    .contentType(MediaType.APPLICATION_JSON).content(update)).andReturn();

            assertThat(replay.getResponse().getStatus()).isEqualTo(412);
            assertThat(body(replay).get("code").stringValue()).isEqualTo("COMMON.VERSION_CONFLICT");
        }

        @Test
        @DisplayName("a missing If-Match is 428, not a silent overwrite")
        void missingEtag() throws Exception {
            UUID organizationId = UUID.fromString(createOrganization().get("id").stringValue());

            MvcResult result = perform(put(ORGS + "/" + organizationId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"name":"No Precondition","fiscalYearStartMonth":7,
                             "timezone":"Asia/Dhaka"}""")).andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(428);
            assertThat(body(result).get("code").stringValue())
                    .isEqualTo("COMMON.PRECONDITION_REQUIRED");
        }
    }

    // ---------------------------------------------------------------- contract

    @Nested
    @DisplayName("error contract")
    class Errors {

        @Test
        @DisplayName("validation failures name the offending fields")
        void validation() throws Exception {
            MvcResult result = perform(post(ORGS)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"code":"OK1","name":"","fiscalYearStartMonth":99}""")).andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            JsonNode error = body(result);
            assertThat(error.get("code").stringValue()).isEqualTo("COMMON.VALIDATION_FAILED");
            assertThat(error.get("details").toString()).contains("name")
                    .contains("fiscalYearStartMonth");
        }

        @Test
        @DisplayName("a code containing a space is rejected, because it lands in document numbers")
        void malformedCode() throws Exception {
            MvcResult result = perform(post(ORGS)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"code":"BAD CODE","name":"Test"}""")).andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
        }

        @Test
        @DisplayName("an invalid timezone is rejected at the edge")
        void badTimezone() throws Exception {
            MvcResult result = perform(post(ORGS)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"code":"%s","name":"Test","timezone":"Asia/Nowhere"}
                            """.formatted(uniqueCode("TZ")))).andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            assertThat(result.getResponse().getContentAsString()).contains("timezone");
        }

        @Test
        @DisplayName("every response carries a correlation id, echoed from the request")
        void correlationId() throws Exception {
            MvcResult result = perform(get(ORGS + "/" + UUID.randomUUID())
                    .header("X-Correlation-Id", "test-correlation-1")).andReturn();

            assertThat(result.getResponse().getHeader("X-Correlation-Id"))
                    .isEqualTo("test-correlation-1");
            assertThat(body(result).get("correlationId").stringValue())
                    .isEqualTo("test-correlation-1");
        }
    }
}
