package com.oakebase.catalog;

import com.oakebase.catalog.internal.permission.CatalogPermission;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * <strong>Test 6 of the nine mandatory tests, third module.</strong> A user scoped to organization
 * A cannot read or mutate organization B's category or product by supplying its id directly. Same
 * shape as {@code LocationIsolationIT} and {@code identity}'s {@code OrganizationBoundRolesIT}.
 *
 * <p>Catalog has no scope narrower than organization — see plan 05's "Permissions" — so unlike
 * location isolation there is only one boundary to prove: organization A's user against organization
 * B's data. {@code uom}/{@code tax-code} are excluded: they are global by design, visible to every
 * organization, which is the point tested directly in {@code CatalogApiIT}.
 */
@DisplayName("catalog isolation")
@AutoConfigureMockMvc
class CatalogIsolationIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TokenIssuer tokens;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID organizationA;
    private UUID organizationB;
    private UUID categoryB;
    private UUID productA;
    private UUID productB;
    private UUID uomId;
    private UUID secondUomId;

    /** Holds {@code CATEGORY_*}/{@code PRODUCT_*} — deliberately no {@code PRICE_*} — within organization A only. */
    private String adminOfA;

    /** Holds {@code PRODUCT_READ} only within organization A — cannot manage anything. */
    private String readerOfA;

    /** Holds {@code PRODUCT_READ} and both {@code PRICE_*} permissions within organization A only. */
    private String priceAdminOfA;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void setUp() {
        organizationA = TestIdentities.organization(jdbc, "OA");
        organizationB = TestIdentities.organization(jdbc, "OB");

        uomId = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Kilogram') RETURNING id
                """, UUID.class, unique("KG"));
        secondUomId = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Gram') RETURNING id
                """, UUID.class, unique("G"));

        categoryB = jdbc.queryForObject("""
                INSERT INTO catalog.category (organization_id, code, name)
                VALUES (?, ?, 'Category B') RETURNING id
                """, UUID.class, organizationB, unique("CB"));

        productA = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Product A', ?) RETURNING id
                """, UUID.class, organizationA, unique("PA"), uomId);

        productB = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Product B', ?) RETURNING id
                """, UUID.class, organizationB, unique("PB"), uomId);

        UUID account = TestIdentities.account(jdbc, "admin", organizationA);
        UUID role = TestIdentities.role(jdbc, "CA", "Catalog Admin", organizationA,
                CatalogPermission.CATEGORY_READ.code(), CatalogPermission.CATEGORY_MANAGE.code(),
                CatalogPermission.PRODUCT_READ.code(), CatalogPermission.PRODUCT_MANAGE.code());
        TestIdentities.assign(jdbc, account, role, "ORGANIZATION", organizationA);
        adminOfA = "Bearer " + tokens.issue(PrincipalType.STAFF, account);

        UUID readerAccount = TestIdentities.account(jdbc, "reader", organizationA);
        UUID readerRole = TestIdentities.role(jdbc, "CR", "Catalog Reader", organizationA,
                CatalogPermission.PRODUCT_READ.code());
        TestIdentities.assign(jdbc, readerAccount, readerRole, "ORGANIZATION", organizationA);
        readerOfA = "Bearer " + tokens.issue(PrincipalType.STAFF, readerAccount);

        UUID priceAccount = TestIdentities.account(jdbc, "pricer", organizationA);
        UUID priceRole = TestIdentities.role(jdbc, "CP", "Price Admin", organizationA,
                CatalogPermission.PRODUCT_READ.code(), CatalogPermission.PRICE_READ.code(),
                CatalogPermission.PRICE_MANAGE.code());
        TestIdentities.assign(jdbc, priceAccount, priceRole, "ORGANIZATION", organizationA);
        priceAdminOfA = "Bearer " + tokens.issue(PrincipalType.STAFF, priceAccount);
    }

    private ResultActions asAdminOfA(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, adminOfA));
    }

    private ResultActions asReaderOfA(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, readerOfA));
    }

    private ResultActions asPriceAdminOfA(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, priceAdminOfA));
    }

    private static String code(String body) {
        return body == null || body.isBlank() ? "" : com.jayway.jsonpath.JsonPath.read(body, "$.code");
    }

    // ---------------------------------------------------------------- category

    @Test
    @DisplayName("reading another organization's category by direct id is 404, not 403")
    void cannotReadCategoryInOtherOrganization() throws Exception {
        asAdminOfA(get("/api/v1/categories/" + categoryB))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("an out-of-scope category is indistinguishable from one that does not exist")
    void categoryOutOfScopeLooksLikeAbsent() throws Exception {
        String outOfScope = asAdminOfA(get("/api/v1/categories/" + categoryB))
                .andReturn().getResponse().getContentAsString();
        String neverExisted = asAdminOfA(get("/api/v1/categories/" + UUID.randomUUID()))
                .andReturn().getResponse().getContentAsString();

        assertThat(code(outOfScope)).isEqualTo(code(neverExisted));
    }

    @Test
    @DisplayName("updating another organization's category by direct id is 404, not 403")
    void cannotUpdateCategoryInOtherOrganization() throws Exception {
        asAdminOfA(put("/api/v1/categories/" + categoryB)
                .header(HttpHeaders.IF_MATCH, "\"0\"")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name":"Renamed By Someone Else"}
                        """))
                .andExpect(status().isNotFound());

        String name = jdbc.queryForObject(
                "SELECT name FROM catalog.category WHERE id = ?", String.class, categoryB);
        assertThat(name).as("and nothing was written").isEqualTo("Category B");
    }

    @Test
    @DisplayName("archiving another organization's category by direct id is 404, not 403")
    void cannotArchiveCategoryInOtherOrganization() throws Exception {
        asAdminOfA(post("/api/v1/categories/" + categoryB + "/archive"))
                .andExpect(status().isNotFound());

        String status = jdbc.queryForObject(
                "SELECT status FROM catalog.category WHERE id = ?", String.class, categoryB);
        assertThat(status).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("listing organization B's categories from A's admin returns nothing, not everything")
    void listingOtherOrganizationReturnsEmpty() throws Exception {
        asAdminOfA(get("/api/v1/categories?organizationId=" + organizationB))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .content().json("{\"items\":[],\"nextCursor\":null}"));
    }

    // ---------------------------------------------------------------- product

    @Test
    @DisplayName("reading another organization's product by direct id is 404, not 403")
    void cannotReadProductInOtherOrganization() throws Exception {
        asAdminOfA(get("/api/v1/products/" + productB))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("a product's variants are unreachable through another organization's id")
    void cannotReadVariantsOfProductInOtherOrganization() throws Exception {
        asAdminOfA(get("/api/v1/products/" + productB + "/variants"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("another organization's product price is unreachable")
    void cannotReadPriceOfProductInOtherOrganization() throws Exception {
        asAdminOfA(get("/api/v1/products/" + productB + "/price?organizationId=" + organizationA))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("creating a category in organization B is refused")
    void cannotCreateInOtherOrganization() throws Exception {
        // CATEGORY_MANAGE at organization A is not authority over organization B — grants do not
        // cross organizations.
        asAdminOfA(post("/api/v1/categories")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"organizationId":"%s","code":"NEW1","name":"New Category"}
                        """.formatted(organizationB)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("an unauthenticated caller gets 401, not 404")
    void unauthenticatedIsUnauthorized() throws Exception {
        mvc.perform(get("/api/v1/categories/" + categoryB))
                .andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------------- price
    //
    // cannotReadPriceOfProductInOtherOrganization above proves cross-organization access is
    // refused, but proves nothing about PRICE_READ/PRICE_MANAGE specifically: adminOfA lacks
    // PRODUCT_READ on productB too, so it never reaches the price check at all. These close that —
    // see the module-auditor finding that motivated them.

    @Test
    @DisplayName("PRODUCT_READ alone does not authorize reading a price — PRICE_READ is checked separately")
    void cannotReadPriceWithoutPriceRead() throws Exception {
        asAdminOfA(get("/api/v1/products/" + productA + "/price?organizationId=" + organizationA))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("PRODUCT_MANAGE alone does not authorize setting a price — PRICE_MANAGE is checked separately")
    void cannotSetPriceWithoutPriceManage() throws Exception {
        asAdminOfA(put("/api/v1/products/" + productA + "/price")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"organizationId":"%s","price":10.00}
                        """.formatted(organizationA)))
                .andExpect(status().isForbidden());

        Integer rowCount = jdbc.queryForObject(
                "SELECT count(*) FROM catalog.price_list WHERE product_id = ?", Integer.class, productA);
        assertThat(rowCount).as("nothing was written").isZero();
    }

    @Test
    @DisplayName("holding PRICE_MANAGE at organization A actually can set productA's price")
    void priceAdminCanSetPriceInOwnOrganization() throws Exception {
        // The positive control: without this, every refusal above could just as easily mean the
        // whole endpoint is broken rather than that authorization is doing its job.
        asPriceAdminOfA(put("/api/v1/products/" + productA + "/price")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"organizationId":"%s","price":10.00}
                        """.formatted(organizationA)))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("naming the wrong organization for a real product is treated as the product not existing")
    void priceOrganizationMismatchIsProductNotFound() throws Exception {
        // priceAdminOfA genuinely holds PRICE_MANAGE — at organization A. productA belongs to
        // organization A. But the request names organization B, which does not own productA:
        // requireMatchingOrganization must refuse this as PRODUCT.NOT_FOUND, not silently write a
        // price row that claims organization B owns organization A's product.
        MvcResult result = asPriceAdminOfA(put("/api/v1/products/" + productA + "/price")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"organizationId":"%s","price":10.00}
                        """.formatted(organizationB)))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(code(result.getResponse().getContentAsString())).isEqualTo("PRODUCT.NOT_FOUND");

        Integer rowCount = jdbc.queryForObject(
                "SELECT count(*) FROM catalog.price_list WHERE product_id = ?", Integer.class, productA);
        assertThat(rowCount).as("nothing was written under either organization").isZero();
    }

    // ---------------------------------------------------------------- conversions
    //
    // Entirely untested before this — see the module-auditor finding.

    @Test
    @DisplayName("PRODUCT_READ alone does not authorize creating a conversion — PRODUCT_MANAGE is required")
    void cannotCreateConversionWithoutProductManage() throws Exception {
        asReaderOfA(post("/api/v1/products/" + productA + "/conversions")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"fromUomId":"%s","toUomId":"%s","factor":1000}
                        """.formatted(uomId, secondUomId)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("PRODUCT_MANAGE at organization A actually can create a conversion on productA")
    void productManageCanCreateConversionInOwnOrganization() throws Exception {
        // The positive control for the pair above.
        asAdminOfA(post("/api/v1/products/" + productA + "/conversions")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"fromUomId":"%s","toUomId":"%s","factor":1000}
                        """.formatted(uomId, secondUomId)))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("PRODUCT_READ alone does not authorize deleting a conversion")
    void cannotDeleteConversionWithoutProductManage() throws Exception {
        UUID conversionId = createConversionOnProductA();

        asReaderOfA(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete("/api/v1/products/" + productA + "/conversions/" + conversionId))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("another organization's product conversions are unreachable — list, create and delete")
    void cannotReachConversionsOfProductInOtherOrganization() throws Exception {
        asAdminOfA(get("/api/v1/products/" + productB + "/conversions"))
                .andExpect(status().isNotFound());

        asAdminOfA(post("/api/v1/products/" + productB + "/conversions")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"fromUomId":"%s","toUomId":"%s","factor":1000}
                        """.formatted(uomId, secondUomId)))
                .andExpect(status().isNotFound());

        asAdminOfA(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete("/api/v1/products/" + productB + "/conversions/" + UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    private UUID createConversionOnProductA() throws Exception {
        MvcResult created = asAdminOfA(post("/api/v1/products/" + productA + "/conversions")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"fromUomId":"%s","toUomId":"%s","factor":1000}
                        """.formatted(uomId, secondUomId)))
                .andExpect(status().isCreated())
                .andReturn();

        return UUID.fromString(com.jayway.jsonpath.JsonPath.read(
                created.getResponse().getContentAsString(), "$.id"));
    }
}
