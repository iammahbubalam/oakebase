package com.oakebase.supplier;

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
 * The vertical slice, end to end: HTTP in, database out, real Postgres. See
 * {@code CatalogApiIT} for the conventions this follows.
 *
 * <p>A super admin throughout — this class is about supplier behaviour, not authorization.
 * {@code SupplierIsolationIT} is test 6 and covers the scope boundary.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("supplier API")
class SupplierApiIT extends AbstractIntegrationTest {

    private static final String SUPPLIERS = "/api/v1/suppliers";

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

    private JsonNode createSupplier(UUID forOrganization, String extraFields) throws Exception {
        MvcResult result = perform(post(SUPPLIERS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","code":"%s","name":"Agro Traders"%s}
                                """.formatted(forOrganization, uniqueCode("SUP"),
                                extraFields == null ? "" : "," + extraFields)))
                .andReturn();
        assertThat(result.getResponse().getStatus())
                .as(result.getResponse().getContentAsString())
                .isEqualTo(201);
        return body(result);
    }

    private UUID createSupplierId() throws Exception {
        return UUID.fromString(createSupplier(organizationId, null).get("id").stringValue());
    }

    // ---------------------------------------------------------------- supplier

    @Nested
    @DisplayName("crud")
    class Crud {

        @Test
        @DisplayName("create defaults kind to COMPANY, preferred to false, and status to ACTIVE")
        void createDefaults() throws Exception {
            JsonNode created = createSupplier(organizationId, null);
            assertThat(created.get("supplierKind").stringValue()).isEqualTo("COMPANY");
            assertThat(created.get("preferred").asBoolean()).isFalse();
            assertThat(created.get("status").stringValue()).isEqualTo("ACTIVE");
        }

        @Test
        @DisplayName("create accepts the full realistic field set — an individual paid by mobile banking")
        void createIndividualWithMobileBanking() throws Exception {
            JsonNode created = createSupplier(organizationId, """
                    "supplierKind":"INDIVIDUAL","nationalId":"1990123456789",
                    "category":"Raw Milk","leadTimeDays":1,
                    "preferredPaymentMethod":"MOBILE_BANKING","mobileBankingProvider":"BKASH",
                    "mobileBankingNumber":"01712345678"
                    """);

            assertThat(created.get("supplierKind").stringValue()).isEqualTo("INDIVIDUAL");
            assertThat(created.get("nationalId").stringValue()).isEqualTo("1990123456789");
            assertThat(created.get("preferredPaymentMethod").stringValue())
                    .isEqualTo("MOBILE_BANKING");
            assertThat(created.get("mobileBankingProvider").stringValue()).isEqualTo("BKASH");
        }

        @Test
        @DisplayName("get, update in place with a correct If-Match, and list")
        void crud() throws Exception {
            JsonNode created = createSupplier(organizationId, """
                    "bin":"001234567-0202","paymentTermsDays":30
                    """);
            UUID id = UUID.fromString(created.get("id").stringValue());

            assertThat(perform(get(SUPPLIERS + "/" + id)).andReturn().getResponse().getStatus())
                    .isEqualTo(200);

            MvcResult updated = perform(put(SUPPLIERS + "/" + id)
                            .header(HttpHeaders.IF_MATCH, "\"0\"")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name":"Agro Traders Ltd","supplierKind":"COMPANY",
                                     "paymentTermsDays":45}
                                    """))
                    .andReturn();

            assertThat(updated.getResponse().getStatus())
                    .as(updated.getResponse().getContentAsString())
                    .isEqualTo(200);
            assertThat(body(updated).get("name").stringValue()).isEqualTo("Agro Traders Ltd");
            assertThat(body(updated).get("paymentTermsDays").intValue()).isEqualTo(45);

            assertThat(perform(get(SUPPLIERS).param("organizationId", organizationId.toString()))
                    .andReturn().getResponse().getContentAsString())
                    .contains("Agro Traders Ltd");
        }

        @Test
        @DisplayName("PUT omitting supplierKind is refused — it must not silently default, unlike "
                + "every other optional field. Found by the definition-of-done audit, 2026-09-08: "
                + "a PUT naming only \"name\" used to reset a stored INDIVIDUAL supplier to COMPANY.")
        void updateWithoutSupplierKindRefused() throws Exception {
            UUID id = createSupplierId();

            MvcResult result = perform(put(SUPPLIERS + "/" + id)
                            .header(HttpHeaders.IF_MATCH, "\"0\"")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name":"Missing Kind"}
                                    """))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
        }

        @Test
        @DisplayName("an INDIVIDUAL supplier's kind survives a full-replace update that repeats it")
        void updatePreservesSupplierKindWhenRepeated() throws Exception {
            JsonNode created = createSupplier(organizationId, """
                    "supplierKind":"INDIVIDUAL","nationalId":"1990123456789"
                    """);
            UUID id = UUID.fromString(created.get("id").stringValue());

            MvcResult updated = perform(put(SUPPLIERS + "/" + id)
                            .header(HttpHeaders.IF_MATCH, "\"0\"")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name":"Abdul Karim Dairy","supplierKind":"INDIVIDUAL",
                                     "nationalId":"1990123456789"}
                                    """))
                    .andReturn();

            assertThat(updated.getResponse().getStatus())
                    .as(updated.getResponse().getContentAsString())
                    .isEqualTo(200);
            assertThat(body(updated).get("supplierKind").stringValue()).isEqualTo("INDIVIDUAL");
            assertThat(body(updated).get("nationalId").stringValue()).isEqualTo("1990123456789");
        }

        @Test
        @DisplayName("a stale If-Match is refused with 412")
        void staleIfMatchRefused() throws Exception {
            UUID id = createSupplierId();

            MvcResult result = perform(put(SUPPLIERS + "/" + id)
                            .header(HttpHeaders.IF_MATCH, "\"99\"")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name":"Whoever Got There Second","supplierKind":"COMPANY"}
                                    """))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(412);
        }

        @Test
        @DisplayName("archive then activate round-trips")
        void archiveAndActivate() throws Exception {
            UUID id = createSupplierId();

            assertThat(perform(post(SUPPLIERS + "/" + id + "/archive")).andReturn()
                    .getResponse().getStatus()).isEqualTo(200);
            MvcResult reactivated = perform(post(SUPPLIERS + "/" + id + "/activate")).andReturn();
            assertThat(reactivated.getResponse().getStatus()).isEqualTo(200);
            assertThat(body(reactivated).get("status").stringValue()).isEqualTo("ACTIVE");
        }

        @Test
        @DisplayName("a duplicate code within one organization is refused")
        void duplicateCodeRefused() throws Exception {
            String code = uniqueCode("DUP");
            perform(post(SUPPLIERS).contentType(MediaType.APPLICATION_JSON).content("""
                    {"organizationId":"%s","code":"%s","name":"First"}
                    """.formatted(organizationId, code)));

            MvcResult second = perform(post(SUPPLIERS).contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"organizationId":"%s","code":"%s","name":"Second"}
                                    """.formatted(organizationId, code)))
                    .andReturn();

            assertThat(second.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(second).get("code").stringValue()).isEqualTo("SUPPLIER.CODE_TAKEN");
        }

        @Test
        @DisplayName("the same code in a different organization is allowed")
        void sameCodeDifferentOrganizationAllowed() throws Exception {
            UUID otherOrg = TestIdentities.organization(jdbc, "OO");
            String code = uniqueCode("SHARE");

            perform(post(SUPPLIERS).contentType(MediaType.APPLICATION_JSON).content("""
                    {"organizationId":"%s","code":"%s","name":"Org A's supplier"}
                    """.formatted(organizationId, code)));

            MvcResult second = perform(post(SUPPLIERS).contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"organizationId":"%s","code":"%s","name":"Org B's supplier"}
                                    """.formatted(otherOrg, code)))
                    .andReturn();

            assertThat(second.getResponse().getStatus()).isEqualTo(201);
        }

        @Test
        @DisplayName("a duplicate BIN within one organization is refused, elsewhere allowed")
        void binUniquenessIsPerOrganization() throws Exception {
            String bin = "00" + uniqueCode("");
            createSupplier(organizationId, "\"bin\":\"" + bin + "\"");

            MvcResult second = perform(post(SUPPLIERS).contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"organizationId":"%s","code":"%s","name":"Second","bin":"%s"}
                                    """.formatted(organizationId, uniqueCode("SUP"), bin)))
                    .andReturn();
            assertThat(second.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(second).get("code").stringValue()).isEqualTo("SUPPLIER.BIN_TAKEN");

            UUID otherOrg = TestIdentities.organization(jdbc, "OO");
            MvcResult third = perform(post(SUPPLIERS).contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"organizationId":"%s","code":"%s","name":"Third","bin":"%s"}
                                    """.formatted(otherOrg, uniqueCode("SUP"), bin)))
                    .andReturn();
            assertThat(third.getResponse().getStatus()).isEqualTo(201);
        }

        @Test
        @DisplayName("negative payment terms are refused")
        void negativePaymentTermsRefused() throws Exception {
            MvcResult result = perform(post(SUPPLIERS).contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"organizationId":"%s","code":"%s","name":"Bad Terms",
                                     "paymentTermsDays":-5}
                                    """.formatted(organizationId, uniqueCode("BAD"))))
                    .andReturn();
            assertThat(result.getResponse().getStatus()).isEqualTo(400);
        }
    }

    // ---------------------------------------------------------------- addresses

    @Nested
    @DisplayName("addresses")
    class Addresses {

        @Test
        @DisplayName("create, update in place, and delete")
        void crud() throws Exception {
            UUID supplierId = createSupplierId();
            String addressUrl = SUPPLIERS + "/" + supplierId + "/addresses";

            MvcResult created = perform(post(addressUrl).contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"addressType":"REGISTERED",
                                     "address":{"line1":"House 12, Road 5","city":"Dhaka",
                                                "country":"BD"}}
                                    """))
                    .andReturn();
            assertThat(created.getResponse().getStatus())
                    .as(created.getResponse().getContentAsString())
                    .isEqualTo(201);
            UUID addressId = UUID.fromString(body(created).get("id").stringValue());

            assertThat(perform(get(addressUrl)).andReturn().getResponse().getContentAsString())
                    .contains("Dhaka");

            MvcResult updated = perform(put(addressUrl + "/" + addressId)
                            .header(HttpHeaders.IF_MATCH, "\"0\"")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"addressType":"SHIPPING",
                                     "address":{"line1":"Shop 4, Karwan Bazar","city":"Dhaka",
                                                "country":"BD"},"isDefault":true}
                                    """))
                    .andReturn();
            assertThat(updated.getResponse().getStatus()).isEqualTo(200);
            assertThat(body(updated).get("addressType").stringValue()).isEqualTo("SHIPPING");
            assertThat(body(updated).get("isDefault").asBoolean()).isTrue();

            assertThat(perform(delete(addressUrl + "/" + addressId)).andReturn()
                    .getResponse().getStatus()).isEqualTo(204);
            assertThat(perform(get(addressUrl)).andReturn().getResponse().getContentAsString())
                    .doesNotContain(addressId.toString());
        }

        @Test
        @DisplayName("an address under a supplier that does not exist is 404")
        void addressUnderMissingSupplierIsNotFound() throws Exception {
            MvcResult result = perform(get(SUPPLIERS + "/" + UUID.randomUUID() + "/addresses"))
                    .andReturn();
            assertThat(result.getResponse().getStatus()).isEqualTo(404);
        }
    }

    // ---------------------------------------------------------------- contacts

    @Nested
    @DisplayName("contacts")
    class Contacts {

        @Test
        @DisplayName("create, update in place, and delete")
        void crud() throws Exception {
            UUID supplierId = createSupplierId();
            String contactUrl = SUPPLIERS + "/" + supplierId + "/contacts";

            MvcResult created = perform(post(contactUrl).contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name":"Karim","phone":"01712345678"}
                                    """))
                    .andReturn();
            assertThat(created.getResponse().getStatus())
                    .as(created.getResponse().getContentAsString())
                    .isEqualTo(201);
            UUID contactId = UUID.fromString(body(created).get("id").stringValue());

            MvcResult updated = perform(put(contactUrl + "/" + contactId)
                            .header(HttpHeaders.IF_MATCH, "\"0\"")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name":"Karim Uddin","phone":"01712345678","primary":true}
                                    """))
                    .andReturn();
            assertThat(updated.getResponse().getStatus()).isEqualTo(200);
            assertThat(body(updated).get("name").stringValue()).isEqualTo("Karim Uddin");
            assertThat(body(updated).get("primary").asBoolean()).isTrue();

            assertThat(perform(delete(contactUrl + "/" + contactId)).andReturn()
                    .getResponse().getStatus()).isEqualTo(204);
        }
    }
}
