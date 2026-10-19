package com.oakebase.catalog;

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

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The vertical slice, end to end: HTTP in, database out, real Postgres. See
 * {@code OrganizationApiIT} for the conventions this follows.
 *
 * <p>A super admin throughout — this class is about catalog behaviour, not authorization.
 * {@code CatalogIsolationIT} is test 6 and covers the scope boundary; a super admin passes every
 * check here and would prove nothing there.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("catalog API")
class CatalogApiIT extends AbstractIntegrationTest {

    private static final String UOMS = "/api/v1/uoms";
    private static final String TAX_CODES = "/api/v1/tax-codes";
    private static final String CATEGORIES = "/api/v1/categories";
    private static final String PRODUCTS = "/api/v1/products";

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

    // ---------------------------------------------------------------- fixtures

    private JsonNode createUom() throws Exception {
        MvcResult result = perform(post(UOMS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","code":"%s","name":"Kilogram"}
                                """.formatted(organizationId, uniqueCode("KG"))))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result);
    }

    /** The ids of every unit, following the cursor page by page. */
    private java.util.List<String> listedUomIds() throws Exception {
        java.util.List<String> ids = new java.util.ArrayList<>();
        String cursor = null;
        do {
            MvcResult page = perform(cursor == null ? get(UOMS) : get(UOMS).param("cursor", cursor)).andReturn();
            assertThat(page.getResponse().getStatus()).isEqualTo(200);
            JsonNode body = body(page);
            body.get("items").forEach(item -> ids.add(item.get("id").stringValue()));
            cursor = body.get("nextCursor").isNull() ? null : body.get("nextCursor").stringValue();
        } while (cursor != null);
        return ids;
    }

    private UUID createUomId() throws Exception {
        return UUID.fromString(createUom().get("id").stringValue());
    }

    private UUID createCategoryId(UUID forOrganization) throws Exception {
        MvcResult result = perform(post(CATEGORIES)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","code":"%s","name":"Dairy"}
                                """.formatted(forOrganization, uniqueCode("CAT"))))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return UUID.fromString(body(result).get("id").stringValue());
    }

    private JsonNode createProduct(UUID forOrganization, UUID baseUomId, String extraFields)
            throws Exception {
        MvcResult result = perform(post(PRODUCTS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","code":"%s","name":"Milk 1L",
                                 "baseUomId":"%s"%s}
                                """.formatted(forOrganization, uniqueCode("PRD"), baseUomId,
                                extraFields == null ? "" : "," + extraFields)))
                .andReturn();
        assertThat(result.getResponse().getStatus())
                .as(result.getResponse().getContentAsString())
                .isEqualTo(201);
        return body(result);
    }

    private UUID createProductId(UUID forOrganization, UUID baseUomId) throws Exception {
        return UUID.fromString(createProduct(forOrganization, baseUomId, null).get("id").stringValue());
    }

    // ---------------------------------------------------------------- uom

    @Nested
    @DisplayName("unit of measure")
    class Uoms {

        @Test
        @DisplayName("create, list and update — global, no organization on the row")
        void crud() throws Exception {
            JsonNode created = createUom();
            UUID id = UUID.fromString(created.get("id").stringValue());
            assertThat(created.get("status").stringValue()).isEqualTo("ACTIVE");

            // Units are global and the suite shares one database, so the list is longer than a page: follow the cursor
            // until the unit just made turns up (a fixed first page held it only while few tests had made units).
            assertThat(listedUomIds()).contains(id.toString());

            MvcResult updated = perform(put(UOMS + "/" + id)
                            .header(HttpHeaders.IF_MATCH, "\"0\"")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"organizationId":"%s","name":"Kilo"}
                                    """.formatted(organizationId)))
                    .andReturn();

            assertThat(updated.getResponse().getStatus()).isEqualTo(200);
            assertThat(body(updated).get("name").stringValue()).isEqualTo("Kilo");
        }

        @Test
        @DisplayName("a duplicate code is refused regardless of organization")
        void codeIsGloballyUnique() throws Exception {
            String code = uniqueCode("DUP");
            perform(post(UOMS).contentType(MediaType.APPLICATION_JSON).content("""
                    {"organizationId":"%s","code":"%s","name":"First"}
                    """.formatted(organizationId, code)));

            MvcResult second = perform(post(UOMS).contentType(MediaType.APPLICATION_JSON).content("""
                    {"organizationId":"%s","code":"%s","name":"Second"}
                    """.formatted(organizationId, code))).andReturn();

            assertThat(second.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(second).get("code").stringValue()).isEqualTo("CATALOG.UOM_CODE_TAKEN");
        }
    }

    // ---------------------------------------------------------------- tax code

    @Nested
    @DisplayName("tax code")
    class TaxCodes {

        @Test
        @DisplayName("create and update, rate and inclusivity intact")
        void crud() throws Exception {
            MvcResult created = perform(post(TAX_CODES)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"organizationId":"%s","code":"%s","name":"VAT",
                                     "rate":15.00,"priceInclusive":true}
                                    """.formatted(organizationId, uniqueCode("VI"))))
                    .andReturn();

            assertThat(created.getResponse().getStatus()).isEqualTo(201);
            JsonNode view = body(created);
            assertThat(view.get("rate").asDecimal()).isEqualByComparingTo("15.00");
            assertThat(view.get("priceInclusive").asBoolean()).isTrue();

            UUID id = UUID.fromString(view.get("id").stringValue());
            MvcResult updated = perform(put(TAX_CODES + "/" + id)
                            .header(HttpHeaders.IF_MATCH, "\"0\"")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"organizationId":"%s","name":"VAT Standard","rate":10.00}
                                    """.formatted(organizationId)))
                    .andReturn();

            assertThat(updated.getResponse().getStatus()).isEqualTo(200);
            assertThat(body(updated).get("rate").asDecimal()).isEqualByComparingTo("10.00");
        }

        @Test
        @DisplayName("a rate outside 0-100 is rejected at the boundary")
        void rateOutOfBound() throws Exception {
            MvcResult result = perform(post(TAX_CODES)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"organizationId":"%s","code":"%s","name":"Bad","rate":150}
                            """.formatted(organizationId, uniqueCode("BAD")))).andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
        }
    }

    // ---------------------------------------------------------------- category

    @Nested
    @DisplayName("category")
    class Categories {

        @Test
        @DisplayName("create, list by organization, archive then activate")
        void crudAndLifecycle() throws Exception {
            UUID id = createCategoryId(organizationId);

            assertThat(perform(get(CATEGORIES + "?organizationId=" + organizationId))
                    .andReturn().getResponse().getContentAsString())
                    .contains("Dairy");

            perform(post(CATEGORIES + "/" + id + "/archive"));
            assertThat(body(perform(get(CATEGORIES + "/" + id)).andReturn())
                    .get("status").stringValue()).isEqualTo("ARCHIVED");

            perform(post(CATEGORIES + "/" + id + "/activate"));
            assertThat(body(perform(get(CATEGORIES + "/" + id)).andReturn())
                    .get("status").stringValue()).isEqualTo("ACTIVE");
        }

        @Test
        @DisplayName("a duplicate code within one organization is refused")
        void duplicateCodeSameOrganization() throws Exception {
            String code = uniqueCode("DUP");
            perform(post(CATEGORIES).contentType(MediaType.APPLICATION_JSON).content("""
                    {"organizationId":"%s","code":"%s","name":"First"}
                    """.formatted(organizationId, code)));

            MvcResult second = perform(post(CATEGORIES)
                    .contentType(MediaType.APPLICATION_JSON).content("""
                            {"organizationId":"%s","code":"%s","name":"Second"}
                            """.formatted(organizationId, code))).andReturn();

            assertThat(second.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(second).get("code").stringValue())
                    .isEqualTo("CATALOG.CATEGORY_CODE_TAKEN");
        }

        @Test
        @DisplayName("the same code under a different organization is allowed")
        void sameCodeDifferentOrganization() throws Exception {
            UUID otherOrg = TestIdentities.organization(jdbc, "OO");
            String code = uniqueCode("SHARED");

            for (UUID org : new UUID[]{organizationId, otherOrg}) {
                MvcResult result = perform(post(CATEGORIES)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","code":"%s","name":"Cat"}
                                """.formatted(org, code))).andReturn();
                assertThat(result.getResponse().getStatus()).isEqualTo(201);
            }
        }

        @Test
        @DisplayName("archiving a category does not freeze products still filed under it")
        void archivingDoesNotFreezeItsProducts() throws Exception {
            UUID uomId = createUomId();
            UUID categoryId = createCategoryId(organizationId);
            JsonNode product = createProduct(organizationId, uomId,
                    "\"categoryId\":\"" + categoryId + "\"");
            UUID productId = UUID.fromString(product.get("id").stringValue());

            perform(post(CATEGORIES + "/" + categoryId + "/archive"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .status().isOk());

            // Renaming re-sends the product's own unchanged categoryId — a full replace, like every
            // other PUT here. That must not force the category to still be active: only a genuinely
            // *new* categoryId should be re-validated.
            MvcResult renamed = perform(put(PRODUCTS + "/" + productId)
                            .header(HttpHeaders.IF_MATCH, "\"0\"")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name":"Renamed","baseUomId":"%s","categoryId":"%s"}
                                    """.formatted(uomId, categoryId)))
                    .andReturn();

            assertThat(renamed.getResponse().getStatus())
                    .as(renamed.getResponse().getContentAsString())
                    .isEqualTo(200);
            assertThat(body(renamed).get("name").stringValue()).isEqualTo("Renamed");
        }
    }

    // ---------------------------------------------------------------- product

    @Nested
    @DisplayName("product")
    class Products {

        @Test
        @DisplayName("create, read, list, update, archive then activate")
        void crudAndLifecycle() throws Exception {
            UUID uomId = createUomId();
            JsonNode created = createProduct(organizationId, uomId, null);
            UUID id = UUID.fromString(created.get("id").stringValue());

            assertThat(perform(get(PRODUCTS + "?organizationId=" + organizationId))
                    .andReturn().getResponse().getContentAsString())
                    .contains("Milk 1L");

            MvcResult updated = perform(put(PRODUCTS + "/" + id)
                            .header(HttpHeaders.IF_MATCH, "\"0\"")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name":"Milk 1 Litre","baseUomId":"%s"}
                                    """.formatted(uomId)))
                    .andReturn();
            assertThat(updated.getResponse().getStatus()).isEqualTo(200);
            assertThat(body(updated).get("name").stringValue()).isEqualTo("Milk 1 Litre");

            perform(post(PRODUCTS + "/" + id + "/archive"));
            assertThat(body(perform(get(PRODUCTS + "/" + id)).andReturn())
                    .get("status").stringValue()).isEqualTo("ARCHIVED");

            perform(post(PRODUCTS + "/" + id + "/activate"));
            assertThat(body(perform(get(PRODUCTS + "/" + id)).andReturn())
                    .get("status").stringValue()).isEqualTo("ACTIVE");
        }

        @Test
        @DisplayName("attributes round-trip through create and read, opaque and untouched")
        void attributesRoundTrip() throws Exception {
            UUID uomId = createUomId();
            JsonNode created = createProduct(organizationId, uomId,
                    "\"attributes\":{\"fatContentPercent\":3.5,\"flavour\":\"plain\"}");

            assertThat(created.get("attributes").get("flavour").stringValue()).isEqualTo("plain");

            UUID id = UUID.fromString(created.get("id").stringValue());
            JsonNode fetched = body(perform(get(PRODUCTS + "/" + id)).andReturn());
            assertThat(fetched.get("attributes").get("fatContentPercent").doubleValue())
                    .isEqualTo(3.5);
        }

        @Test
        @DisplayName("a duplicate code within one organization is refused")
        void duplicateCode() throws Exception {
            UUID uomId = createUomId();
            String code = uniqueCode("DUP");

            String payload = """
                    {"organizationId":"%s","code":"%s","name":"First","baseUomId":"%s"}
                    """.formatted(organizationId, code, uomId);
            perform(post(PRODUCTS).contentType(MediaType.APPLICATION_JSON).content(payload));

            MvcResult second = perform(post(PRODUCTS)
                    .contentType(MediaType.APPLICATION_JSON).content(payload)).andReturn();

            assertThat(second.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(second).get("code").stringValue()).isEqualTo("PRODUCT.CODE_TAKEN");
        }

        @Test
        @DisplayName("a duplicate barcode within one organization is refused")
        void duplicateBarcode() throws Exception {
            UUID uomId = createUomId();
            String barcode = "890" + (System.nanoTime() % 1000000000L);

            createProduct(organizationId, uomId, "\"barcode\":\"" + barcode + "\"");

            MvcResult second = perform(post(PRODUCTS)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"organizationId":"%s","code":"%s","name":"Second","baseUomId":"%s",
                             "barcode":"%s"}
                            """.formatted(organizationId, uniqueCode("B2"), uomId, barcode)))
                    .andReturn();

            assertThat(second.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(second).get("code").stringValue()).isEqualTo("PRODUCT.BARCODE_TAKEN");
        }

        @Test
        @DisplayName("the same barcode under a different organization is allowed")
        void sameBarcodeDifferentOrganization() throws Exception {
            UUID uomId = createUomId();
            UUID otherOrg = TestIdentities.organization(jdbc, "OO");
            String barcode = "891" + (System.nanoTime() % 1000000000L);

            createProduct(organizationId, uomId, "\"barcode\":\"" + barcode + "\"");
            MvcResult second = perform(post(PRODUCTS)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"organizationId":"%s","code":"%s","name":"Second","baseUomId":"%s",
                             "barcode":"%s"}
                            """.formatted(otherOrg, uniqueCode("B3"), uomId, barcode)))
                    .andReturn();

            assertThat(second.getResponse().getStatus()).isEqualTo(201);
        }

        @Test
        @DisplayName("batch-tracked without a shelf life is refused")
        void batchTrackedRequiresShelfLife() throws Exception {
            UUID uomId = createUomId();
            MvcResult result = perform(post(PRODUCTS)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"organizationId":"%s","code":"%s","name":"Yogurt","baseUomId":"%s",
                             "batchTracked":true}
                            """.formatted(organizationId, uniqueCode("YOG"), uomId))).andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            assertThat(body(result).get("code").stringValue())
                    .isEqualTo("PRODUCT.SHELF_LIFE_REQUIRED");
        }

        @Test
        @DisplayName("an invalid category reference is refused")
        void invalidCategory() throws Exception {
            UUID uomId = createUomId();
            MvcResult result = perform(post(PRODUCTS)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"organizationId":"%s","code":"%s","name":"n","baseUomId":"%s",
                             "categoryId":"%s"}
                            """.formatted(organizationId, uniqueCode("IC"), uomId,
                            UUID.randomUUID()))).andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            assertThat(body(result).get("code").stringValue())
                    .isEqualTo("PRODUCT.CATEGORY_NOT_FOUND");
        }

        @Test
        @DisplayName("a category from a different organization is refused")
        void categoryFromDifferentOrganization() throws Exception {
            UUID uomId = createUomId();
            UUID otherOrg = TestIdentities.organization(jdbc, "OO");
            UUID categoryInOtherOrg = createCategoryId(otherOrg);

            MvcResult result = perform(post(PRODUCTS)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"organizationId":"%s","code":"%s","name":"n","baseUomId":"%s",
                             "categoryId":"%s"}
                            """.formatted(organizationId, uniqueCode("XC"), uomId, categoryInOtherOrg)))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            assertThat(body(result).get("code").stringValue())
                    .isEqualTo("PRODUCT.CATEGORY_NOT_FOUND");
        }

        // -------------------------------------------------------- variants

        @Nested
        @DisplayName("variants")
        class Variants {

            @Test
            @DisplayName("a variant assigned to a product appears in that product's variant list")
            void variantAppearsInList() throws Exception {
                UUID uomId = createUomId();
                UUID parent = createProductId(organizationId, uomId);
                JsonNode variant = createProduct(organizationId, uomId,
                        "\"parentProductId\":\"" + parent + "\"");

                assertThat(variant.get("parentProductId").stringValue()).isEqualTo(parent.toString());

                MvcResult listed = perform(get(PRODUCTS + "/" + parent + "/variants")).andReturn();
                assertThat(listed.getResponse().getContentAsString())
                        .contains(variant.get("id").stringValue());
            }

            @Test
            @DisplayName("nothing inherited or merged — an unrelated product never appears")
            void variantsListIsExact() throws Exception {
                UUID uomId = createUomId();
                UUID parent = createProductId(organizationId, uomId);
                UUID unrelated = createProductId(organizationId, uomId);

                MvcResult listed = perform(get(PRODUCTS + "/" + parent + "/variants")).andReturn();
                assertThat(listed.getResponse().getContentAsString())
                        .doesNotContain(unrelated.toString());
            }

            @Test
            @DisplayName("a parent from a different organization is refused")
            void parentFromDifferentOrganization() throws Exception {
                UUID uomId = createUomId();
                UUID otherOrg = TestIdentities.organization(jdbc, "OO");
                UUID parentInOtherOrg = createProductId(otherOrg, uomId);

                MvcResult result = perform(post(PRODUCTS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","code":"%s","name":"n","baseUomId":"%s",
                                 "parentProductId":"%s"}
                                """.formatted(organizationId, uniqueCode("XP"), uomId, parentInOtherOrg)))
                        .andReturn();

                assertThat(result.getResponse().getStatus()).isEqualTo(400);
                assertThat(body(result).get("code").stringValue())
                        .isEqualTo("PRODUCT.PARENT_NOT_FOUND");
            }

            @Test
            @DisplayName("a real id in another organization and a nonexistent id give the identical error — rule 16")
            void parentErrorIsNotAnExistenceOracle() throws Exception {
                // The property that makes one shared code worth it: without this, a caller holding
                // only PRODUCT_MANAGE in their own organization could use a distinguishing code as
                // an oracle for which ids are real in organizations they cannot otherwise see. Same
                // shape as LocationIsolationIT.outOfScopeLooksLikeAbsent.
                UUID uomId = createUomId();
                UUID otherOrg = TestIdentities.organization(jdbc, "OO");
                UUID parentInOtherOrg = createProductId(otherOrg, uomId);

                MvcResult crossOrg = perform(post(PRODUCTS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","code":"%s","name":"n","baseUomId":"%s",
                                 "parentProductId":"%s"}
                                """.formatted(organizationId, uniqueCode("XP1"), uomId, parentInOtherOrg)))
                        .andReturn();

                MvcResult nonexistent = perform(post(PRODUCTS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","code":"%s","name":"n","baseUomId":"%s",
                                 "parentProductId":"%s"}
                                """.formatted(organizationId, uniqueCode("XP2"), uomId, UUID.randomUUID())))
                        .andReturn();

                assertThat(crossOrg.getResponse().getStatus())
                        .isEqualTo(nonexistent.getResponse().getStatus());
                assertThat(body(crossOrg).get("code").stringValue())
                        .isEqualTo(body(nonexistent).get("code").stringValue())
                        .isEqualTo("PRODUCT.PARENT_NOT_FOUND");
            }

            @Test
            @DisplayName("a product that already has variants cannot itself become one — one level deep, the other direction")
            void alreadyHasVariantsCannotBecomeAVariant() throws Exception {
                UUID uomId = createUomId();
                UUID hasVariants = createProductId(organizationId, uomId);
                createProduct(organizationId, uomId, "\"parentProductId\":\"" + hasVariants + "\"");
                UUID wouldBeNewParent = createProductId(organizationId, uomId);

                MvcResult result = perform(put(PRODUCTS + "/" + hasVariants)
                                .header(HttpHeaders.IF_MATCH, "\"0\"")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"name":"n","baseUomId":"%s","parentProductId":"%s"}
                                        """.formatted(uomId, wouldBeNewParent)))
                        .andReturn();

                assertThat(result.getResponse().getStatus())
                        .as(result.getResponse().getContentAsString())
                        .isEqualTo(400);
                assertThat(body(result).get("code").stringValue())
                        .isEqualTo("PRODUCT.ALREADY_HAS_VARIANTS");
            }

            @Test
            @DisplayName("two separate edits cannot build a depth-2 chain one edge at a time")
            void twoEdgesCannotBuildADepth2Chain() throws Exception {
                UUID uomId = createUomId();
                UUID a = createProductId(organizationId, uomId);
                UUID b = createProductId(organizationId, uomId);
                UUID c = createProductId(organizationId, uomId);

                // B becomes a variant of A — legal on its own.
                perform(put(PRODUCTS + "/" + b)
                        .header(HttpHeaders.IF_MATCH, "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"n","baseUomId":"%s","parentProductId":"%s"}
                                """.formatted(uomId, a)))
                        .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                                .status().isOk());

                // Now A has a variant (B). Making A a variant of C would put B two levels deep.
                MvcResult result = perform(put(PRODUCTS + "/" + a)
                                .header(HttpHeaders.IF_MATCH, "\"0\"")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"name":"n","baseUomId":"%s","parentProductId":"%s"}
                                        """.formatted(uomId, c)))
                        .andReturn();

                assertThat(result.getResponse().getStatus())
                        .as(result.getResponse().getContentAsString())
                        .isEqualTo(400);
                assertThat(body(result).get("code").stringValue())
                        .isEqualTo("PRODUCT.ALREADY_HAS_VARIANTS");
            }

            @Test
            @DisplayName("a parent that already has a parent of its own is refused — one level deep")
            void parentCannotItselfHaveAParent() throws Exception {
                UUID uomId = createUomId();
                UUID grandparent = createProductId(organizationId, uomId);
                JsonNode child = createProduct(organizationId, uomId,
                        "\"parentProductId\":\"" + grandparent + "\"");
                UUID childId = UUID.fromString(child.get("id").stringValue());

                MvcResult result = perform(post(PRODUCTS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","code":"%s","name":"n","baseUomId":"%s",
                                 "parentProductId":"%s"}
                                """.formatted(organizationId, uniqueCode("GC"), uomId, childId)))
                        .andReturn();

                assertThat(result.getResponse().getStatus()).isEqualTo(400);
                assertThat(body(result).get("code").stringValue())
                        .isEqualTo("PRODUCT.PARENT_HAS_PARENT");
            }
        }

        // -------------------------------------------------------- conversions

        @Nested
        @DisplayName("unit-of-measure conversions")
        class Conversions {

            @Test
            @DisplayName("create, list, then delete")
            void createListDelete() throws Exception {
                UUID kg = createUomId();
                UUID g = createUomId();
                UUID product = createProductId(organizationId, kg);

                MvcResult created = perform(post(PRODUCTS + "/" + product + "/conversions")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"fromUomId":"%s","toUomId":"%s","factor":1000}
                                        """.formatted(kg, g)))
                        .andReturn();
                assertThat(created.getResponse().getStatus()).isEqualTo(201);
                UUID conversionId = UUID.fromString(body(created).get("id").stringValue());

                assertThat(perform(get(PRODUCTS + "/" + product + "/conversions"))
                        .andReturn().getResponse().getContentAsString())
                        .contains(conversionId.toString());

                perform(delete(PRODUCTS + "/" + product + "/conversions/" + conversionId))
                        .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                                .status().isNoContent());

                assertThat(perform(get(PRODUCTS + "/" + product + "/conversions"))
                        .andReturn().getResponse().getContentAsString())
                        .doesNotContain(conversionId.toString());
            }

            @Test
            @DisplayName("the same unit on both sides is refused")
            void sameUnitRefused() throws Exception {
                UUID kg = createUomId();
                UUID product = createProductId(organizationId, kg);

                MvcResult result = perform(post(PRODUCTS + "/" + product + "/conversions")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"fromUomId":"%s","toUomId":"%s","factor":1}
                                        """.formatted(kg, kg)))
                        .andReturn();

                assertThat(result.getResponse().getStatus()).isEqualTo(400);
                assertThat(body(result).get("code").stringValue())
                        .isEqualTo("PRODUCT.CONVERSION_SAME_UNIT");
            }

            @Test
            @DisplayName("a duplicate (from, to) pair is refused")
            void duplicatePairRefused() throws Exception {
                UUID kg = createUomId();
                UUID g = createUomId();
                UUID product = createProductId(organizationId, kg);

                String payload = """
                        {"fromUomId":"%s","toUomId":"%s","factor":1000}
                        """.formatted(kg, g);
                perform(post(PRODUCTS + "/" + product + "/conversions")
                        .contentType(MediaType.APPLICATION_JSON).content(payload));

                MvcResult second = perform(post(PRODUCTS + "/" + product + "/conversions")
                                .contentType(MediaType.APPLICATION_JSON).content(payload))
                        .andReturn();

                assertThat(second.getResponse().getStatus()).isEqualTo(409);
                assertThat(body(second).get("code").stringValue())
                        .isEqualTo("PRODUCT.CONVERSION_EXISTS");
            }

            @Test
            @DisplayName("a factor that is not strictly positive is rejected at the boundary")
            void nonPositiveFactorRejected() throws Exception {
                UUID kg = createUomId();
                UUID g = createUomId();
                UUID product = createProductId(organizationId, kg);

                MvcResult result = perform(post(PRODUCTS + "/" + product + "/conversions")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"fromUomId":"%s","toUomId":"%s","factor":0}
                                        """.formatted(kg, g)))
                        .andReturn();

                assertThat(result.getResponse().getStatus()).isEqualTo(400);
            }
        }

        // -------------------------------------------------------- price

        @Nested
        @DisplayName("price")
        class Price {

            @Test
            @DisplayName("no price set yet is 404")
            void notFoundBeforeSet() throws Exception {
                UUID uomId = createUomId();
                UUID product = createProductId(organizationId, uomId);

                MvcResult result = perform(get(PRODUCTS + "/" + product + "/price"
                        + "?organizationId=" + organizationId)).andReturn();

                assertThat(result.getResponse().getStatus()).isEqualTo(404);
                assertThat(body(result).get("code").stringValue()).isEqualTo("PRODUCT.PRICE_NOT_FOUND");
            }

            @Test
            @DisplayName("more than 4 decimal places is refused rather than silently rounded")
            void tooManyDecimalPlacesRejected() throws Exception {
                UUID uomId = createUomId();
                UUID product = createProductId(organizationId, uomId);

                MvcResult result = perform(put(PRODUCTS + "/" + product + "/price")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"organizationId":"%s","price":10.123456}
                                        """.formatted(organizationId)))
                        .andReturn();

                assertThat(result.getResponse().getStatus()).isEqualTo(400);

                Integer rowCount = jdbc.queryForObject(
                        "SELECT count(*) FROM catalog.price_list WHERE product_id = ?",
                        Integer.class, product);
                assertThat(rowCount).as("nothing was written").isZero();
            }

            @Test
            @DisplayName("first PUT creates; second PUT updates the same row, not a second one")
            void upsertIsOneRow() throws Exception {
                UUID uomId = createUomId();
                UUID product = createProductId(organizationId, uomId);

                MvcResult first = perform(put(PRODUCTS + "/" + product + "/price")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"organizationId":"%s","price":10.00}
                                        """.formatted(organizationId)))
                        .andReturn();
                assertThat(first.getResponse().getStatus()).isEqualTo(200);
                assertThat(body(first).get("version").asLong()).isZero();

                MvcResult second = perform(put(PRODUCTS + "/" + product + "/price")
                                .header(HttpHeaders.IF_MATCH, "\"0\"")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"organizationId":"%s","price":12.50}
                                        """.formatted(organizationId)))
                        .andReturn();
                assertThat(second.getResponse().getStatus()).isEqualTo(200);
                assertThat(body(second).get("price").asDecimal()).isEqualByComparingTo("12.50");
                assertThat(body(second).get("version").asLong()).isEqualTo(1);

                Integer rowCount = jdbc.queryForObject(
                        "SELECT count(*) FROM catalog.price_list WHERE product_id = ?",
                        Integer.class, product);
                assertThat(rowCount).as("one row, updated in place, not two").isEqualTo(1);
            }

            @Test
            @DisplayName("updating an existing price without If-Match is 428")
            void missingIfMatchOnUpdate() throws Exception {
                UUID uomId = createUomId();
                UUID product = createProductId(organizationId, uomId);

                perform(put(PRODUCTS + "/" + product + "/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","price":10.00}
                                """.formatted(organizationId)));

                MvcResult result = perform(put(PRODUCTS + "/" + product + "/price")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"organizationId":"%s","price":11.00}
                                        """.formatted(organizationId)))
                        .andReturn();

                assertThat(result.getResponse().getStatus()).isEqualTo(428);
            }
        }
    }

    /**
     * Core plan 18: every list is {@code {items, nextCursor}}, keyset-paged by (code, id). Seeded
     * with raw SQL in a fresh organization, so the pager is checked against rows it did not write
     * and no other test's products shift the pages.
     */
    @Nested
    @DisplayName("paging")
    class Paging {

        private UUID freshOrganization() {
            return jdbc.queryForObject("""
                    INSERT INTO organization.organization (code, name) VALUES (?, 'Paging Co') RETURNING id
                    """, UUID.class, uniqueCode("PG"));
        }

        private List<String> walk(String path, UUID organization, int limit) throws Exception {
            List<String> codes = new ArrayList<>();
            String cursor = null;
            int pages = 0;
            do {
                MockHttpServletRequestBuilder request = get(path);
                if (organization != null) {
                    request.param("organizationId", organization.toString());
                }
                JsonNode page = body(perform(request
                                .param("limit", String.valueOf(limit))
                                .param("cursor", cursor == null ? "" : cursor))
                        .andExpect(status().isOk())
                        .andReturn());
                page.get("items").forEach(item -> codes.add(item.get("code").stringValue()));
                cursor = page.get("nextCursor").isNull() ? null : page.get("nextCursor").stringValue();
                assertThat(++pages).as("pager must terminate").isLessThan(1000);
            } while (cursor != null);
            return codes;
        }

        @Test
        @DisplayName("products walk every row exactly once, in code order, across pages")
        void productsPageByCode() throws Exception {
            UUID organization = freshOrganization();
            UUID uom = createUomId();
            for (String code : List.of("E-5", "A-1", "C-3", "B-2", "D-4")) {
                jdbc.update("""
                        INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                        VALUES (?, ?, ?, ?)
                        """, organization, code, "Product " + code, uom);
            }

            assertThat(walk(PRODUCTS, organization, 2)).containsExactly("A-1", "B-2", "C-3", "D-4", "E-5");
            assertThat(walk(PRODUCTS, organization, 5)).containsExactly("A-1", "B-2", "C-3", "D-4", "E-5");
        }

        @Test
        @DisplayName("120 rows at the default limit: three pages, each row once, and an insert between pages neither repeats nor skips")
        void cursorIsStableAcrossAnInsert() throws Exception {
            UUID organization = freshOrganization();
            UUID uom = createUomId();
            jdbc.update("""
                    INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                    SELECT ?, 'P-' || lpad(n::text, 3, '0'), 'Product ' || n, ? FROM generate_series(1, 120) n
                    """, organization, uom);

            JsonNode first = body(perform(get(PRODUCTS).param("organizationId", organization.toString()))
                    .andReturn());
            assertThat(first.get("items")).hasSize(50);
            assertThat(first.get("items").get(49).get("code").stringValue()).isEqualTo("P-050");

            // One row lands behind the cursor, one ahead of it. The walk must not revisit the first
            // and must pick up the second.
            for (String code : List.of("P-010A", "P-099A")) {
                jdbc.update("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, ?, ?)",
                        organization, code, code, uom);
            }

            List<String> rest = new ArrayList<>();
            String cursor = first.get("nextCursor").stringValue();
            int pages = 1;
            while (cursor != null) {
                JsonNode page = body(perform(get(PRODUCTS).param("organizationId", organization.toString())
                        .param("cursor", cursor)).andReturn());
                page.get("items").forEach(item -> rest.add(item.get("code").stringValue()));
                cursor = page.get("nextCursor").isNull() ? null : page.get("nextCursor").stringValue();
                pages++;
            }
            assertThat(pages).isEqualTo(3);
            assertThat(rest).hasSize(71).doesNotHaveDuplicates()
                    .contains("P-051", "P-099A", "P-120").doesNotContain("P-050", "P-010A");
        }

        @Test
        @DisplayName("categories walk every row exactly once, in code order, across pages")
        void categoriesPageByCode() throws Exception {
            UUID organization = freshOrganization();
            for (String code : List.of("FROZEN", "BAKERY", "DAIRY")) {
                jdbc.update("INSERT INTO catalog.category (organization_id, code, name) VALUES (?, ?, ?)",
                        organization, code, code);
            }

            assertThat(walk(CATEGORIES, organization, 2)).containsExactly("BAKERY", "DAIRY", "FROZEN");
        }

        @Test
        @DisplayName("the global lists (units, tax codes) walk in code order, nothing repeated or skipped")
        void globalListsPageByCode() throws Exception {
            String prefix = uniqueCode("PGU");
            for (String suffix : List.of("C", "A", "B")) {
                jdbc.update("INSERT INTO catalog.uom (code, name) VALUES (?, 'Paging unit')", prefix + suffix);
                jdbc.update("INSERT INTO catalog.tax_code (code, name, rate) VALUES (?, 'Paging tax', 0)",
                        prefix + suffix);
            }

            for (String path : List.of(UOMS, TAX_CODES)) {
                List<String> codes = walk(path, null, 7);
                assertThat(codes).as(path).doesNotHaveDuplicates()
                        .containsSubsequence(prefix + "A", prefix + "B", prefix + "C");
            }
        }

        @Test
        @DisplayName("a cursor from another list, or a garbled one, is 400 COMMON.INVALID_CURSOR")
        void foreignCursorIsRefused() throws Exception {
            UUID organization = freshOrganization();
            for (String code : List.of("BAKERY", "DAIRY")) {
                jdbc.update("INSERT INTO catalog.category (organization_id, code, name) VALUES (?, ?, ?)",
                        organization, code, code);
            }
            String categoryCursor = body(perform(get(CATEGORIES)
                            .param("organizationId", organization.toString()).param("limit", "1"))
                    .andReturn()).get("nextCursor").stringValue();

            for (String bad : List.of(categoryCursor, "garbled!")) {
                MvcResult result = perform(get(PRODUCTS)
                                .param("organizationId", organization.toString()).param("cursor", bad))
                        .andReturn();
                assertThat(result.getResponse().getStatus()).isEqualTo(400);
                assertThat(body(result).get("code").stringValue()).isEqualTo("COMMON.INVALID_CURSOR");
            }
        }
    }
}
