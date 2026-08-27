package com.oakebase.organization;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.oakebase.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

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
    private static final String BRANCHES = "/api/v1/branches";
    private static final String WAREHOUSES = "/api/v1/warehouses";

    /**
     * Built by {@code @AutoConfigureMockMvc}, not by {@code webAppContextSetup}. The difference
     * matters: the manual builder registers controllers but no servlet filters, so
     * {@code CorrelationIdFilter} never runs and every correlation id comes back null — a gap
     * that would have hidden the filter being broken entirely.
     */
    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    private MockMvc mvc() {
        return mvc;
    }

    /** Unique per call, so tests never collide on the code uniqueness constraints. */
    private static String uniqueCode(String prefix) {
        return prefix + (System.nanoTime() % 100000);
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode createOrganization() throws Exception {
        MvcResult result = mvc().perform(post(ORGS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"%s","name":"Test Co","legalName":"Test Co Ltd",
                                 "bin":"001234567-0101"}
                                """.formatted(uniqueCode("ORG"))))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result);
    }

    private JsonNode createBranch(UUID organizationId) throws Exception {
        MvcResult result = mvc().perform(post(BRANCHES)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","code":"%s","name":"Dhaka Branch",
                                 "address":{"line1":"12 Gulshan Ave","city":"Dhaka",
                                            "district":"Dhaka","postalCode":"1212","country":"BD"}}
                                """.formatted(organizationId, uniqueCode("BR"))))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result);
    }

    // ---------------------------------------------------------------- happy path

    @Nested
    @DisplayName("creating the hierarchy")
    class Creation {

        @Test
        @DisplayName("organization to branch to warehouse")
        void fullChain() throws Exception {
            JsonNode organization = createOrganization();
            assertThat(organization.get("status").asText()).isEqualTo("ACTIVE");
            assertThat(organization.get("baseCurrency").asText()).isEqualTo("BDT");
            assertThat(organization.get("fiscalYearStartMonth").asInt()).isEqualTo(7);
            assertThat(organization.get("timezone").asText()).isEqualTo("Asia/Dhaka");
            assertThat(organization.get("version").asLong()).isZero();

            UUID organizationId = UUID.fromString(organization.get("id").asText());
            JsonNode branch = createBranch(organizationId);

            // Code serialises as a bare string, not {"value":"..."} — the wrapper type is invisible.
            assertThat(branch.get("code").isTextual()).isTrue();
            assertThat(branch.get("address").get("city").asText()).isEqualTo("Dhaka");

            // A warehouse belongs to the organization, not to the branch just created.
            MvcResult warehouse = mvc().perform(post(WAREHOUSES)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"organizationId":"%s","code":"%s","name":"Main Store"}
                                    """.formatted(organizationId, uniqueCode("WH"))))
                    .andReturn();

            assertThat(warehouse.getResponse().getStatus()).isEqualTo(201);
            JsonNode created = body(warehouse);
            assertThat(created.get("type").asText()).isEqualTo("MAIN");
            // Absent in the request. Negative stock is opt-in, never a default.
            assertThat(created.get("allowNegativeStock").asBoolean()).isFalse();

            // Nested listing hangs off the organization, because that is what owns warehouses.
            assertThat(mvc().perform(get(ORGS + "/" + organizationId + "/warehouses"))
                    .andReturn().getResponse().getContentAsString())
                    .contains("Main Store");
        }

        @Test
        @DisplayName("the seeded organization exists")
        void seedApplied() throws Exception {
            String all = mvc().perform(get(ORGS)).andReturn().getResponse().getContentAsString();
            assertThat(all).contains("MAIN").contains("Main Organization");
        }
    }

    // ---------------------------------------------------------------- rules

    @Nested
    @DisplayName("business rules")
    class Rules {

        @Test
        @DisplayName("a duplicate code within one organization is refused")
        void duplicateCode() throws Exception {
            UUID organizationId = UUID.fromString(createOrganization().get("id").asText());
            String code = uniqueCode("DUP");

            String payload = """
                    {"organizationId":"%s","code":"%s","name":"First"}
                    """.formatted(organizationId, code);

            mvc().perform(post(BRANCHES).contentType(MediaType.APPLICATION_JSON).content(payload));

            MvcResult second = mvc().perform(post(BRANCHES)
                    .contentType(MediaType.APPLICATION_JSON).content(payload)).andReturn();

            assertThat(second.getResponse().getStatus()).isEqualTo(409);
            JsonNode error = body(second);
            assertThat(error.get("code").asText()).isEqualTo("BRANCH.CODE_TAKEN");
            assertThat(error.get("correlationId").asText()).isNotBlank();
        }

        @Test
        @DisplayName("the same branch code under a different organization is allowed")
        void codesAreScopedToOrganization() throws Exception {
            UUID first = UUID.fromString(createOrganization().get("id").asText());
            UUID second = UUID.fromString(createOrganization().get("id").asText());
            String code = uniqueCode("SHARED");

            for (UUID organizationId : new UUID[]{first, second}) {
                MvcResult result = mvc().perform(post(BRANCHES)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","code":"%s","name":"Branch"}
                                """.formatted(organizationId, code))).andReturn();

                assertThat(result.getResponse().getStatus()).isEqualTo(201);
            }
        }

        @Test
        @DisplayName("an organization with active branches cannot be archived")
        void archiveGuard() throws Exception {
            UUID organizationId = UUID.fromString(createOrganization().get("id").asText());
            createBranch(organizationId);

            MvcResult result = mvc().perform(post(ORGS + "/" + organizationId + "/archive"))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(result).get("code").asText())
                    .isEqualTo("ORGANIZATION.HAS_ACTIVE_BRANCHES");
        }

        @Test
        @DisplayName("archive then activate round-trips, and the row is never deleted")
        void archiveThenActivate() throws Exception {
            UUID organizationId = UUID.fromString(createOrganization().get("id").asText());

            mvc().perform(post(ORGS + "/" + organizationId + "/archive"));
            assertThat(body(mvc().perform(get(ORGS + "/" + organizationId)).andReturn())
                    .get("status").asText()).isEqualTo("ARCHIVED");

            mvc().perform(post(ORGS + "/" + organizationId + "/activate"));
            assertThat(body(mvc().perform(get(ORGS + "/" + organizationId)).andReturn())
                    .get("status").asText()).isEqualTo("ACTIVE");
        }

        @Test
        @DisplayName("a branch under an archived organization is refused")
        void inactiveParent() throws Exception {
            UUID organizationId = UUID.fromString(createOrganization().get("id").asText());
            mvc().perform(post(ORGS + "/" + organizationId + "/archive"));

            MvcResult result = mvc().perform(post(BRANCHES)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"organizationId":"%s","code":"%s","name":"Orphan"}
                            """.formatted(organizationId, uniqueCode("OR")))).andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(result).get("code").asText())
                    .isEqualTo("BRANCH.ORGANIZATION_INACTIVE");
        }

        @Test
        @DisplayName("an unknown id is 404, and says which kind of thing was missing")
        void notFound() throws Exception {
            MvcResult result = mvc().perform(get(ORGS + "/" + UUID.randomUUID())).andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(404);
            assertThat(body(result).get("code").asText()).isEqualTo("ORGANIZATION.NOT_FOUND");
        }
    }

    // ---------------------------------------------------------------- concurrency

    @Nested
    @DisplayName("optimistic locking over HTTP")
    class Locking {

        @Test
        @DisplayName("GET returns an ETag and a correct If-Match succeeds")
        void happyPath() throws Exception {
            UUID organizationId = UUID.fromString(createOrganization().get("id").asText());

            MvcResult read = mvc().perform(get(ORGS + "/" + organizationId)).andReturn();
            String etag = read.getResponse().getHeader(HttpHeaders.ETAG);
            assertThat(etag).isEqualTo("\"0\"");

            MvcResult updated = mvc().perform(put(ORGS + "/" + organizationId)
                            .header(HttpHeaders.IF_MATCH, etag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name":"Renamed Co","fiscalYearStartMonth":1,
                                     "timezone":"UTC"}"""))
                    .andReturn();

            assertThat(updated.getResponse().getStatus()).isEqualTo(200);
            assertThat(body(updated).get("name").asText()).isEqualTo("Renamed Co");
            assertThat(body(updated).get("version").asLong()).isEqualTo(1);
            assertThat(updated.getResponse().getHeader(HttpHeaders.ETAG)).isEqualTo("\"1\"");
        }

        @Test
        @DisplayName("a stale If-Match is 412")
        void staleEtag() throws Exception {
            UUID organizationId = UUID.fromString(createOrganization().get("id").asText());

            String update = """
                    {"name":"Second Write","fiscalYearStartMonth":7,"timezone":"Asia/Dhaka"}""";

            mvc().perform(put(ORGS + "/" + organizationId).header(HttpHeaders.IF_MATCH, "\"0\"")
                    .contentType(MediaType.APPLICATION_JSON).content(update));

            // Replaying version 0 is exactly what a second user with a stale page would send.
            MvcResult replay = mvc().perform(put(ORGS + "/" + organizationId)
                    .header(HttpHeaders.IF_MATCH, "\"0\"")
                    .contentType(MediaType.APPLICATION_JSON).content(update)).andReturn();

            assertThat(replay.getResponse().getStatus()).isEqualTo(412);
            assertThat(body(replay).get("code").asText()).isEqualTo("COMMON.VERSION_CONFLICT");
        }

        @Test
        @DisplayName("a missing If-Match is 428, not a silent overwrite")
        void missingEtag() throws Exception {
            UUID organizationId = UUID.fromString(createOrganization().get("id").asText());

            MvcResult result = mvc().perform(put(ORGS + "/" + organizationId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"name":"No Precondition","fiscalYearStartMonth":7,
                             "timezone":"Asia/Dhaka"}""")).andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(428);
            assertThat(body(result).get("code").asText())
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
            MvcResult result = mvc().perform(post(ORGS)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"code":"OK1","name":"","fiscalYearStartMonth":99}""")).andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            JsonNode error = body(result);
            assertThat(error.get("code").asText()).isEqualTo("COMMON.VALIDATION_FAILED");
            assertThat(error.get("details").toString()).contains("name")
                    .contains("fiscalYearStartMonth");
        }

        @Test
        @DisplayName("a code containing a space is rejected, because it lands in document numbers")
        void malformedCode() throws Exception {
            MvcResult result = mvc().perform(post(ORGS)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"code":"BAD CODE","name":"Test"}""")).andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
        }

        @Test
        @DisplayName("an invalid timezone is rejected at the edge")
        void badTimezone() throws Exception {
            MvcResult result = mvc().perform(post(ORGS)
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
            MvcResult result = mvc().perform(get(ORGS + "/" + UUID.randomUUID())
                    .header("X-Correlation-Id", "test-correlation-1")).andReturn();

            assertThat(result.getResponse().getHeader("X-Correlation-Id"))
                    .isEqualTo("test-correlation-1");
            assertThat(body(result).get("correlationId").asText())
                    .isEqualTo("test-correlation-1");
        }
    }
}
