package com.oakebase.customer;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * The vertical slice, end to end: HTTP in, database out, real Postgres. See {@code SupplierApiIT}
 * for the conventions this follows.
 *
 * <p>A super admin throughout — this class is about customer behaviour, not authorization.
 * {@code CustomerIsolationIT} is test 6 and covers the scope boundary.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("customer API")
class CustomerApiIT extends AbstractIntegrationTest {

    private static final String CUSTOMERS = "/api/v1/customers";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TokenIssuer tokens;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper json;

    private String bearer;
    private UUID organizationId;

    @BeforeEach
    void authenticateAsSuperAdmin() {
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        organizationId = TestIdentities.MAIN_ORGANIZATION;
    }

    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer));
    }

    private static String uniqueCode(String prefix) {
        return UniqueCode.of(prefix);
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode createCustomer(UUID forOrganization, String extraFields) throws Exception {
        MvcResult result = perform(post(CUSTOMERS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","code":"%s","name":"Rahim General Store"%s}
                                """.formatted(forOrganization, uniqueCode("CUST"),
                                extraFields == null ? "" : "," + extraFields)))
                .andReturn();
        assertThat(result.getResponse().getStatus())
                .as(result.getResponse().getContentAsString())
                .isEqualTo(201);
        return body(result);
    }

    private UUID createCustomerId() throws Exception {
        return UUID.fromString(createCustomer(organizationId, null).get("id").stringValue());
    }

    // ---------------------------------------------------------------- crud

    @Nested
    @DisplayName("crud")
    class Crud {

        @Test
        @DisplayName("create defaults stage to LEAD, source to MANUAL, convertedAt to null")
        void createDefaults() throws Exception {
            JsonNode created = createCustomer(organizationId, null);
            assertThat(created.get("stage").stringValue()).isEqualTo("LEAD");
            assertThat(created.get("source").stringValue()).isEqualTo("MANUAL");
            assertThat(created.get("convertedAt").isNull()).isTrue();
        }

        @Test
        @DisplayName("created directly at CUSTOMER stage is converted immediately")
        void createDirectlyAsCustomer() throws Exception {
            JsonNode created = createCustomer(organizationId, "\"stage\":\"CUSTOMER\"");
            assertThat(created.get("stage").stringValue()).isEqualTo("CUSTOMER");
            assertThat(created.get("convertedAt").isNull()).isFalse();
        }

        @Test
        @DisplayName("an e-commerce customer carries its source and external reference")
        void ecommerceCustomer() throws Exception {
            JsonNode created = createCustomer(organizationId, """
                    "source":"ECOMMERCE","externalReference":"shopify-cust-88213"
                    """);
            assertThat(created.get("source").stringValue()).isEqualTo("ECOMMERCE");
            assertThat(created.get("externalReference").stringValue())
                    .isEqualTo("shopify-cust-88213");
        }

        @Test
        @DisplayName("get, update in place with a correct If-Match, and list")
        void crud() throws Exception {
            JsonNode created = createCustomer(organizationId, """
                    "bin":"001234567-0303","creditLimit":50000.00
                    """);
            UUID id = UUID.fromString(created.get("id").stringValue());

            assertThat(perform(get(CUSTOMERS + "/" + id)).andReturn().getResponse().getStatus())
                    .isEqualTo(200);

            MvcResult updated = perform(put(CUSTOMERS + "/" + id)
                            .header(HttpHeaders.IF_MATCH, "\"0\"")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name":"Rahim Bazar","source":"MANUAL","creditLimit":75000.00}
                                    """))
                    .andReturn();

            assertThat(updated.getResponse().getStatus())
                    .as(updated.getResponse().getContentAsString())
                    .isEqualTo(200);
            assertThat(body(updated).get("name").stringValue()).isEqualTo("Rahim Bazar");
            assertThat(body(updated).get("creditLimit").decimalValue())
                    .isEqualByComparingTo("75000.00");

            assertThat(perform(get(CUSTOMERS).param("organizationId", organizationId.toString()))
                    .andReturn().getResponse().getContentAsString())
                    .contains("Rahim Bazar");
        }

        @Test
        @DisplayName("a stale If-Match is refused with 412")
        void staleIfMatchRefused() throws Exception {
            UUID id = createCustomerId();

            MvcResult result = perform(put(CUSTOMERS + "/" + id)
                            .header(HttpHeaders.IF_MATCH, "\"99\"")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name":"Whoever Got There Second","source":"MANUAL"}
                                    """))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(412);
        }

        @Test
        @DisplayName("PUT omitting source is refused — it must not silently default, unlike every "
                + "other optional field. Found by the definition-of-done audit, 2026-09-08: a PUT "
                + "naming only \"name\" used to reset an ECOMMERCE customer's source to MANUAL and "
                + "null its externalReference.")
        void updateWithoutSourceRefused() throws Exception {
            UUID id = createCustomerId();

            MvcResult result = perform(put(CUSTOMERS + "/" + id)
                            .header(HttpHeaders.IF_MATCH, "\"0\"")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name":"Missing Source"}
                                    """))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
        }

        @Test
        @DisplayName("an e-commerce customer's source and external reference survive a full-replace "
                + "update that repeats them")
        void updatePreservesSourceAndReferenceWhenRepeated() throws Exception {
            JsonNode created = createCustomer(organizationId, """
                    "source":"ECOMMERCE","externalReference":"shopify-cust-77000"
                    """);
            UUID id = UUID.fromString(created.get("id").stringValue());

            MvcResult updated = perform(put(CUSTOMERS + "/" + id)
                            .header(HttpHeaders.IF_MATCH, "\"0\"")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name":"Web Buyer Renamed","source":"ECOMMERCE",
                                     "externalReference":"shopify-cust-77000"}
                                    """))
                    .andReturn();

            assertThat(updated.getResponse().getStatus())
                    .as(updated.getResponse().getContentAsString())
                    .isEqualTo(200);
            assertThat(body(updated).get("source").stringValue()).isEqualTo("ECOMMERCE");
            assertThat(body(updated).get("externalReference").stringValue())
                    .isEqualTo("shopify-cust-77000");
        }

        @Test
        @DisplayName("archive then activate round-trips")
        void archiveAndActivate() throws Exception {
            UUID id = createCustomerId();

            assertThat(perform(post(CUSTOMERS + "/" + id + "/archive")).andReturn()
                    .getResponse().getStatus()).isEqualTo(200);
            MvcResult reactivated = perform(post(CUSTOMERS + "/" + id + "/activate")).andReturn();
            assertThat(reactivated.getResponse().getStatus()).isEqualTo(200);
            assertThat(body(reactivated).get("status").stringValue()).isEqualTo("ACTIVE");
        }

        @Test
        @DisplayName("a duplicate code within one organization is refused")
        void duplicateCodeRefused() throws Exception {
            String code = uniqueCode("DUP");
            perform(post(CUSTOMERS).contentType(MediaType.APPLICATION_JSON).content("""
                    {"organizationId":"%s","code":"%s","name":"First"}
                    """.formatted(organizationId, code)));

            MvcResult second = perform(post(CUSTOMERS).contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"organizationId":"%s","code":"%s","name":"Second"}
                                    """.formatted(organizationId, code)))
                    .andReturn();

            assertThat(second.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(second).get("code").stringValue()).isEqualTo("CUSTOMER.CODE_TAKEN");
        }

        @Test
        @DisplayName("a duplicate BIN within one organization is refused, elsewhere allowed")
        void binUniquenessIsPerOrganization() throws Exception {
            String bin = "00" + uniqueCode("");
            createCustomer(organizationId, "\"bin\":\"" + bin + "\"");

            MvcResult second = perform(post(CUSTOMERS).contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"organizationId":"%s","code":"%s","name":"Second","bin":"%s"}
                                    """.formatted(organizationId, uniqueCode("CUST"), bin)))
                    .andReturn();
            assertThat(second.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(second).get("code").stringValue()).isEqualTo("CUSTOMER.BIN_TAKEN");
        }

        @Test
        @DisplayName("a duplicate external reference within one organization is refused — the "
                + "exact check a future e-commerce sync's find-or-create relies on")
        void externalReferenceUniquenessIsPerOrganization() throws Exception {
            String reference = "shopify-" + uniqueCode("");
            createCustomer(organizationId, "\"source\":\"ECOMMERCE\",\"externalReference\":\""
                    + reference + "\"");

            MvcResult second = perform(post(CUSTOMERS).contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"organizationId":"%s","code":"%s","name":"Dup Sync",
                                     "source":"ECOMMERCE","externalReference":"%s"}
                                    """.formatted(organizationId, uniqueCode("CUST"), reference)))
                    .andReturn();
            assertThat(second.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(second).get("code").stringValue())
                    .isEqualTo("CUSTOMER.EXTERNAL_REFERENCE_TAKEN");
        }

        @Test
        @DisplayName("negative credit limit is refused")
        void negativeCreditLimitRefused() throws Exception {
            MvcResult result = perform(post(CUSTOMERS).contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"organizationId":"%s","code":"%s","name":"Bad Limit",
                                     "creditLimit":-100}
                                    """.formatted(organizationId, uniqueCode("BAD"))))
                    .andReturn();
            assertThat(result.getResponse().getStatus()).isEqualTo(400);
        }
    }

    // ---------------------------------------------------------------- pipeline

    @Nested
    @DisplayName("pipeline")
    class Pipeline {

        @Test
        @DisplayName("qualify, then convert — the full funnel, exactly plan 07's walkthrough")
        void qualifyThenConvert() throws Exception {
            UUID id = createCustomerId();

            MvcResult qualified = perform(post(CUSTOMERS + "/" + id + "/qualify")).andReturn();
            assertThat(qualified.getResponse().getStatus()).isEqualTo(200);
            assertThat(body(qualified).get("stage").stringValue()).isEqualTo("PROSPECT");

            MvcResult converted = perform(post(CUSTOMERS + "/" + id + "/convert")).andReturn();
            assertThat(converted.getResponse().getStatus()).isEqualTo(200);
            assertThat(body(converted).get("stage").stringValue()).isEqualTo("CUSTOMER");
            assertThat(body(converted).get("convertedAt").isNull()).isFalse();
        }

        @Test
        @DisplayName("qualify is refused once already converted")
        void qualifyAfterConvertRefused() throws Exception {
            UUID id = createCustomerId();
            perform(post(CUSTOMERS + "/" + id + "/convert"));

            MvcResult result = perform(post(CUSTOMERS + "/" + id + "/qualify")).andReturn();
            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(result.getResponse().getContentAsString())
                    .contains("CUSTOMER.INVALID_STAGE_TRANSITION");
        }

        @Test
        @DisplayName("deactivate then reactivate returns to LEAD")
        void deactivateThenReactivate() throws Exception {
            UUID id = createCustomerId();
            perform(post(CUSTOMERS + "/" + id + "/deactivate"));

            MvcResult reactivated = perform(post(CUSTOMERS + "/" + id + "/reactivate")).andReturn();
            assertThat(reactivated.getResponse().getStatus()).isEqualTo(200);
            assertThat(body(reactivated).get("stage").stringValue()).isEqualTo("LEAD");
        }

        @Test
        @DisplayName("the pipeline view: ?stage=LEAD returns only leads")
        void pipelineViewFiltersByStage() throws Exception {
            UUID leadId = createCustomerId();
            UUID customerId = createCustomerId();
            perform(post(CUSTOMERS + "/" + customerId + "/convert"));

            MvcResult result = perform(get(CUSTOMERS)
                            .param("organizationId", organizationId.toString())
                            .param("stage", "LEAD"))
                    .andReturn();

            String bodyText = result.getResponse().getContentAsString();
            assertThat(bodyText).contains(leadId.toString());
            assertThat(bodyText).doesNotContain(customerId.toString());
        }
    }

    // ---------------------------------------------------------------- addresses

    @Nested
    @DisplayName("addresses")
    class Addresses {

        @Test
        @DisplayName("create, update in place, and delete")
        void crud() throws Exception {
            UUID customerId = createCustomerId();
            String addressUrl = CUSTOMERS + "/" + customerId + "/addresses";

            MvcResult created = perform(post(addressUrl).contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"addressType":"SHIPPING",
                                     "address":{"line1":"Shop 4, Karwan Bazar","city":"Dhaka",
                                                "country":"BD"}}
                                    """))
                    .andReturn();
            assertThat(created.getResponse().getStatus())
                    .as(created.getResponse().getContentAsString())
                    .isEqualTo(201);
            UUID addressId = UUID.fromString(body(created).get("id").stringValue());

            MvcResult updated = perform(put(addressUrl + "/" + addressId)
                            .header(HttpHeaders.IF_MATCH, "\"0\"")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"addressType":"BILLING",
                                     "address":{"line1":"House 12","city":"Dhaka","country":"BD"},
                                     "isDefault":true}
                                    """))
                    .andReturn();
            assertThat(updated.getResponse().getStatus()).isEqualTo(200);
            assertThat(body(updated).get("addressType").stringValue()).isEqualTo("BILLING");

            assertThat(perform(delete(addressUrl + "/" + addressId)).andReturn()
                    .getResponse().getStatus()).isEqualTo(204);
        }
    }

    // ---------------------------------------------------------------- contacts

    @Nested
    @DisplayName("contacts")
    class Contacts {

        @Test
        @DisplayName("create, update in place, and delete")
        void crud() throws Exception {
            UUID customerId = createCustomerId();
            String contactUrl = CUSTOMERS + "/" + customerId + "/contacts";

            MvcResult created = perform(post(contactUrl).contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name":"Salma Begum","phone":"01712345678"}
                                    """))
                    .andReturn();
            assertThat(created.getResponse().getStatus())
                    .as(created.getResponse().getContentAsString())
                    .isEqualTo(201);
            UUID contactId = UUID.fromString(body(created).get("id").stringValue());

            assertThat(perform(delete(contactUrl + "/" + contactId)).andReturn()
                    .getResponse().getStatus()).isEqualTo(204);
        }
    }

    // ---------------------------------------------------------------- interactions

    @Nested
    @DisplayName("interactions")
    class Interactions {

        @Test
        @DisplayName("log a visit, update it in place, list it, then delete it")
        void crud() throws Exception {
            UUID customerId = createCustomerId();
            String interactionUrl = CUSTOMERS + "/" + customerId + "/interactions";

            MvcResult created = perform(post(interactionUrl)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"interactionType":"VISIT","occurredAt":"2026-09-08T10:00:00Z",
                                     "notes":"Interested in weekly milk delivery"}
                                    """))
                    .andReturn();
            assertThat(created.getResponse().getStatus())
                    .as(created.getResponse().getContentAsString())
                    .isEqualTo(201);
            UUID interactionId = UUID.fromString(body(created).get("id").stringValue());

            assertThat(perform(get(interactionUrl)).andReturn().getResponse().getContentAsString())
                    .contains("weekly milk delivery");

            MvcResult updated = perform(put(interactionUrl + "/" + interactionId)
                            .header(HttpHeaders.IF_MATCH, "\"0\"")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"interactionType":"CALL","occurredAt":"2026-09-08T10:00:00Z",
                                     "notes":"Follow-up call, confirmed order"}
                                    """))
                    .andReturn();
            assertThat(updated.getResponse().getStatus()).isEqualTo(200);
            assertThat(body(updated).get("interactionType").stringValue()).isEqualTo("CALL");

            assertThat(perform(delete(interactionUrl + "/" + interactionId)).andReturn()
                    .getResponse().getStatus()).isEqualTo(204);
        }

        @Test
        @DisplayName("occurredAt may be in the past — logged after the fact")
        void occurredAtCanBeInThePast() throws Exception {
            UUID customerId = createCustomerId();

            MvcResult created = perform(post(CUSTOMERS + "/" + customerId + "/interactions")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"interactionType":"MEETING","occurredAt":"2020-01-01T00:00:00Z"}
                                    """))
                    .andReturn();
            assertThat(created.getResponse().getStatus()).isEqualTo(201);
            assertThat(body(created).get("occurredAt").stringValue())
                    .isEqualTo("2020-01-01T00:00:00Z");
        }
    }

    @Test
    @DisplayName("phone lookup (plan 16): a stored number is found however it is typed; an unknown one "
            + "is 404; a second customer with the same number is refused")
    void phoneLookupAndUniqueness() throws Exception {
        JsonNode created = createCustomer(organizationId,
                "\"phone\":\"01711-555 666\",\"priceCategory\":\"BULK\"");
        assertThat(created.get("phone").stringValue()).isEqualTo("01711555666");
        assertThat(created.get("priceCategory").stringValue()).isEqualTo("BULK");

        MvcResult found = perform(get(CUSTOMERS + "/lookup")
                .param("organizationId", organizationId.toString()).param("phone", "01711 555666")).andReturn();
        assertThat(found.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(found).get("id").stringValue()).isEqualTo(created.get("id").stringValue());

        MvcResult missing = perform(get(CUSTOMERS + "/lookup")
                .param("organizationId", organizationId.toString()).param("phone", "01999000000")).andReturn();
        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(missing).get("code").stringValue()).isEqualTo("CUSTOMER.NOT_FOUND");

        MvcResult duplicate = perform(post(CUSTOMERS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","code":"%s","name":"Someone Else","phone":"01711555666"}
                                """.formatted(organizationId, uniqueCode("DUP"))))
                .andReturn();
        assertThat(duplicate.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(duplicate).get("code").stringValue()).isEqualTo("CUSTOMER.PHONE_TAKEN");

        MvcResult invalid = perform(get(CUSTOMERS + "/lookup")
                .param("organizationId", organizationId.toString()).param("phone", "not a number")).andReturn();
        assertThat(invalid.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(invalid).get("code").stringValue()).isEqualTo("CUSTOMER.PHONE_INVALID");
    }

    @Test
    @DisplayName("editing a customer's phone: taking someone else's number is 409, keeping your own is fine, "
            + "and the same number in another organization is a different customer")
    void phoneUniquenessOnUpdate() throws Exception {
        String mine = uniquePhone();
        String theirs = uniquePhone();
        createCustomer(organizationId, "\"phone\":\"" + mine + "\"");
        UUID other = UUID.fromString(createCustomer(organizationId, "\"phone\":\"" + theirs + "\"").get("id").stringValue());

        MvcResult taken = perform(put(CUSTOMERS + "/" + other).header(HttpHeaders.IF_MATCH, "\"0\"")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Other\",\"source\":\"MANUAL\",\"phone\":\"" + mine + "\"}")).andReturn();
        assertThat(taken.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(taken).get("code").stringValue()).isEqualTo("CUSTOMER.PHONE_TAKEN");

        MvcResult kept = perform(put(CUSTOMERS + "/" + other).header(HttpHeaders.IF_MATCH, "\"0\"")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Other renamed\",\"source\":\"MANUAL\",\"phone\":\"" + theirs + "\"}")).andReturn();
        assertThat(kept.getResponse().getStatus()).as(kept.getResponse().getContentAsString()).isEqualTo(200);

        createCustomer(TestIdentities.organization(jdbc, "PHO"), "\"phone\":\"" + mine + "\"");
    }

    @Test
    @DisplayName("archiving a customer releases their phone number; un-archiving is refused once it is taken")
    void archivingReleasesPhone() throws Exception {
        String phone = uniquePhone();
        UUID old = UUID.fromString(createCustomer(organizationId, "\"phone\":\"" + phone + "\"").get("id").stringValue());
        assertThat(perform(post(CUSTOMERS + "/" + old + "/archive")).andReturn().getResponse().getStatus()).isEqualTo(200);

        MvcResult archivedLookup = perform(get(CUSTOMERS + "/lookup")
                .param("organizationId", organizationId.toString()).param("phone", phone)).andReturn();
        assertThat(archivedLookup.getResponse().getStatus()).as("an archived customer is not found by number")
                .isEqualTo(404);

        UUID newOwner = UUID.fromString(createCustomer(organizationId, "\"phone\":\"" + phone + "\"").get("id").stringValue());
        MvcResult lookup = perform(get(CUSTOMERS + "/lookup")
                .param("organizationId", organizationId.toString()).param("phone", phone)).andReturn();
        assertThat(body(lookup).get("id").stringValue()).isEqualTo(newOwner.toString());

        MvcResult unarchive = perform(post(CUSTOMERS + "/" + old + "/activate")).andReturn();
        assertThat(unarchive.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(unarchive).get("code").stringValue()).isEqualTo("CUSTOMER.PHONE_TAKEN");
    }

    /** The organization is shared with other test classes; a fixed number would collide. */
    private static String uniquePhone() {
        return "019" + String.format("%08d", java.util.concurrent.ThreadLocalRandom.current().nextInt(100_000_000));
    }
}
