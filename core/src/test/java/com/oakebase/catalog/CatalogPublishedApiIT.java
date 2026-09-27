package com.oakebase.catalog;

import com.oakebase.catalog.api.query.PriceQuery;
import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.catalog.api.query.TaxCodeQuery;
import com.oakebase.catalog.api.query.UomConverter;
import com.oakebase.catalog.api.query.UomQuery;
import com.oakebase.catalog.api.view.ConvertedLine;
import com.oakebase.catalog.api.view.ProductSummary;
import com.oakebase.catalog.api.view.ProductView;
import com.oakebase.catalog.api.view.TaxCodeView;
import com.oakebase.catalog.api.view.UomSummary;
import com.oakebase.catalog.api.view.UomView;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.StatementCount;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The contract other modules depend on, exercised the way they will use it: through the interfaces
 * in {@code catalog.api.query}, never through the services. See {@code PublishedApiIT} in
 * {@code organization} for why this exists as its own class and why the fixtures are raw SQL.
 */
@DisplayName("catalog published API")
class CatalogPublishedApiIT extends AbstractIntegrationTest {

    @Autowired
    private jakarta.persistence.EntityManagerFactory entityManagerFactory;

    @Autowired
    private UomConverter uoms;

    @Autowired
    private TaxCodeQuery taxCodes;

    @Autowired
    private ProductQuery products;

    @Autowired
    private UomQuery uomQuery;

    @Autowired
    private PriceQuery prices;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID organization;
    private UUID activeUom;
    private UUID archivedUom;
    private UUID caseUom;
    private UUID activeTaxCode;
    private UUID activeProduct;
    private UUID archivedProduct;
    private UUID batchTrackedProduct;

    private static String unique(String prefix) {
        return prefix + (System.nanoTime() % 1000000);
    }

    @BeforeEach
    void seed() {
        organization = TestIdentities.MAIN_ORGANIZATION;

        activeUom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Kilogram') RETURNING id
                """, UUID.class, unique("KG"));

        archivedUom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name, status) VALUES (?, 'Litre', 'ARCHIVED')
                RETURNING id
                """, UUID.class, unique("L"));

        activeTaxCode = jdbc.queryForObject("""
                INSERT INTO catalog.tax_code (code, name, rate) VALUES (?, 'VAT', 15.00)
                RETURNING id
                """, UUID.class, unique("VAT"));

        activeProduct = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Milk 1L', ?) RETURNING id
                """, UUID.class, organization, unique("PRD"), activeUom);

        archivedProduct = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id, status)
                VALUES (?, ?, 'Old SKU', ?, 'ARCHIVED') RETURNING id
                """, UUID.class, organization, unique("OLD"), activeUom);

        batchTrackedProduct = jdbc.queryForObject("""
                INSERT INTO catalog.product
                    (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days)
                VALUES (?, ?, 'Yogurt', ?, true, 14) RETURNING id
                """, UUID.class, organization, unique("YOG"), activeUom);

        jdbc.update("""
                INSERT INTO catalog.price_list (organization_id, product_id, price)
                VALUES (?, ?, 45.5000)
                """, organization, activeProduct);

        caseUom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Case of 12') RETURNING id
                """, UUID.class, unique("CS"));

        // Only one direction is seeded — convert must derive the inverse itself (UomService's own
        // "Why", proven necessary by the design review's UoM cost-conversion finding).
        jdbc.update("""
                INSERT INTO catalog.uom_conversion (product_id, from_uom_id, to_uom_id, factor)
                VALUES (?, ?, ?, 12)
                """, activeProduct, caseUom, activeUom);
    }

    // ---------------------------------------------------------------- UomConverter

    @Test
    @DisplayName("existsAndActive is true only for a live unit")
    void uomExistsAndActive() {
        assertThat(uoms.existsAndActive(activeUom)).isTrue();
        assertThat(uoms.existsAndActive(archivedUom)).isFalse();
        assertThat(uoms.existsAndActive(UUID.randomUUID())).isFalse();
    }

    @Test
    @DisplayName("findAll includes archived units, ordered by code")
    void uomFindAll() {
        List<UomView> found = uoms.findAll();
        assertThat(found).extracting(view -> view.id()).contains(activeUom, archivedUom);
        assertThat(found).extracting(view -> view.code().value()).isSorted();
    }

    @Test
    @DisplayName("findById returns a view, never an entity")
    void uomFindById() {
        assertThat(uoms.findById(activeUom)).isPresent();
        assertThat(uoms.findById(activeUom).orElseThrow().name()).isEqualTo("Kilogram");
        assertThat(uoms.findById(UUID.randomUUID())).isEmpty();
    }

    // ---------------------------------------------------------------- TaxCodeQuery

    @Test
    @DisplayName("existsAndActive and findById expose the rate")
    void taxCode() {
        assertThat(taxCodes.existsAndActive(activeTaxCode)).isTrue();
        assertThat(taxCodes.existsAndActive(UUID.randomUUID())).isFalse();

        TaxCodeView view = taxCodes.findById(activeTaxCode).orElseThrow();
        assertThat(view.rate()).isEqualByComparingTo("15.00");
        assertThat(view.priceInclusive()).isFalse();
    }

    @Test
    @DisplayName("findAll lists every tax code")
    void taxCodeFindAll() {
        assertThat(taxCodes.findAll()).extracting(view -> view.id()).contains(activeTaxCode);
    }

    // ---------------------------------------------------------------- ProductQuery

    @Test
    @DisplayName("existsAndActive is true only for a live product")
    void productExistsAndActive() {
        assertThat(products.existsAndActive(activeProduct)).isTrue();
        assertThat(products.existsAndActive(archivedProduct)).isFalse();
        assertThat(products.existsAndActive(UUID.randomUUID())).isFalse();
    }

    @Test
    @DisplayName("organizationOf resolves a product to its scope")
    void productOrganizationOf() {
        assertThat(products.organizationOf(activeProduct)).contains(organization);
        assertThat(products.organizationOf(UUID.randomUUID())).isEmpty();
    }

    @Test
    @DisplayName("baseUomOf returns the unit a movement would be recorded in")
    void productBaseUomOf() {
        assertThat(products.baseUomOf(activeProduct)).contains(activeUom);
    }

    @Test
    @DisplayName("isBatchTracked reflects the stored flag, fails closed (true) for an unknown id")
    void productIsBatchTracked() {
        assertThat(products.isBatchTracked(batchTrackedProduct)).isTrue();
        assertThat(products.isBatchTracked(activeProduct)).isFalse();
        // Inventory asks this before every movement. A missing product must fail closed — here that
        // means true, not false: false is the permissive answer for this question (it tells
        // inventory no batch is required), the opposite polarity from
        // WarehouseQuery.allowsNegativeStock, where false is the strict one. See
        // ProductService.isBatchTracked's javadoc.
        assertThat(products.isBatchTracked(UUID.randomUUID())).isTrue();
    }

    @Test
    @DisplayName("findById returns a view carrying the attributes map")
    void productFindById() {
        ProductView view = products.findById(activeProduct).orElseThrow();
        assertThat(view.name()).isEqualTo("Milk 1L");
        assertThat(view.attributes()).isNotNull();
    }

    @Test
    @DisplayName("shelfLifeDaysOf is present for a batch-tracked product, empty otherwise")
    void productShelfLifeDaysOf() {
        assertThat(products.shelfLifeDaysOf(batchTrackedProduct)).contains(14);
        assertThat(products.shelfLifeDaysOf(activeProduct)).isEmpty();
        assertThat(products.shelfLifeDaysOf(UUID.randomUUID())).isEmpty();
    }

    // ---------------------------------------------------------------- UomConverter.convert

    @Test
    @DisplayName("convert is a no-op when the two units are the same")
    void convertSameUnitIsNoOp() {
        ConvertedLine converted = uoms.convert(activeProduct, new BigDecimal("2"),
                new BigDecimal("10.0000"), activeUom, activeUom);

        assertThat(converted.quantity()).isEqualByComparingTo("2");
        assertThat(converted.unitCost()).isEqualByComparingTo("10.0000");
    }

    @Test
    @DisplayName("convert scales quantity up and cost down on the seeded direction — the exact bug "
            + "class the design review found: cost must move opposite quantity, never travel unscaled")
    void convertAppliesStoredFactor() {
        ConvertedLine converted = uoms.convert(activeProduct, new BigDecimal("2"),
                new BigDecimal("120.0000"), caseUom, activeUom);

        assertThat(converted.quantity()).isEqualByComparingTo("24");
        assertThat(converted.unitCost()).isEqualByComparingTo("10.0000");
    }

    @Test
    @DisplayName("convert derives the inverse direction from the one row seeded, factor inverted")
    void convertDerivesInverseDirection() {
        ConvertedLine converted = uoms.convert(activeProduct, new BigDecimal("24"),
                new BigDecimal("10.0000"), activeUom, caseUom);

        assertThat(converted.quantity()).isEqualByComparingTo("2");
        assertThat(converted.unitCost()).isEqualByComparingTo("120.0000");
    }

    @Test
    @DisplayName("convert refuses a pair with no conversion row in either direction")
    void convertRejectsUndefinedPair() {
        assertThatThrownBy(() -> uoms.convert(activeProduct, BigDecimal.ONE, BigDecimal.TEN,
                archivedUom, activeUom))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("PRODUCT.CONVERSION_NOT_DEFINED");
    }

    // ---------------------------------------------------------------- PriceQuery

    @Test
    @DisplayName("find returns the price for the exact organization and product")
    void priceFind() {
        assertThat(prices.find(organization, activeProduct).orElseThrow().price())
                .isEqualByComparingTo("45.5000");
    }

    @Test
    @DisplayName("no price row is empty, not an exception")
    void priceFindEmpty() {
        assertThat(prices.find(organization, batchTrackedProduct)).isEmpty();
        assertThat(prices.find(UUID.randomUUID(), activeProduct)).isEmpty();
    }

    // ---------------------------------------------------------------- database constraints

    @Test
    @DisplayName("the shelf-life CHECK constraint fires on raw SQL, bypassing the service entirely")
    void shelfLifeCheckConstraintFiresOnRawSql() {
        // The belt half of Product.apply's belt-and-braces guard (spec §9.3's pattern): plan 05
        // claimed this was already tested. It was not — only a valid insert existed. This is the
        // cheap half of that claim, closing it for real.
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id, is_batch_tracked)
                VALUES (?, ?, 'Raw check test', ?, true)
                """, organization, unique("RAW"), activeUom))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
                .hasMessageContaining("product_shelf_life_required_if_tracked");
    }

    @Test
    @DisplayName("summariesOf names every id that exists in one statement, drops unknown ids, and runs nothing for none")
    void summariesOfProducts() {
        String firstCode = "S" + (System.nanoTime() % 100000000L);
        UUID first = jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, ?, ?) RETURNING id",
                UUID.class, organization, firstCode, "Product one", activeUom);
        String secondCode = "S" + (System.nanoTime() % 100000000L);
        UUID second = jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, ?, ?) RETURNING id",
                UUID.class, organization, secondCode, "Product two", activeUom);
        String thirdCode = "T" + (System.nanoTime() % 100000000L);
        UUID third = jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, ?, ?) RETURNING id",
                UUID.class, organization, thirdCode, "Product three", activeUom);
        UUID unknown = UUID.randomUUID();

        StatementCount.Counted<Map<UUID, ProductSummary>> counted = StatementCount.of(entityManagerFactory,
                () -> products.summariesOf(List.of(first, second, third, unknown)));

        assertThat(counted.result()).containsOnlyKeys(first, second, third);
        assertThat(counted.result().get(first).code().value()).isEqualTo(firstCode);
        assertThat(counted.result().get(first).name()).isEqualTo("Product one");
        assertThat(counted.statements()).as("one IN query for four ids").isEqualTo(1);
        assertThat(StatementCount.of(entityManagerFactory, () -> products.summariesOf(List.of())).statements())
                .as("no ids, no query").isZero();
    }

    @Test
    @DisplayName("summariesOf names every id that exists in one statement, drops unknown ids, and runs nothing for none")
    void summariesOfUoms() {
        String firstCode = "S" + (System.nanoTime() % 100000000L);
        UUID first = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, ?) RETURNING id",
                UUID.class, firstCode, "Unit one");
        String secondCode = "S" + (System.nanoTime() % 100000000L);
        UUID second = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, ?) RETURNING id",
                UUID.class, secondCode, "Unit two");
        String thirdCode = "T" + (System.nanoTime() % 100000000L);
        UUID third = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, ?) RETURNING id",
                UUID.class, thirdCode, "Unit three");
        UUID unknown = UUID.randomUUID();

        StatementCount.Counted<Map<UUID, UomSummary>> counted = StatementCount.of(entityManagerFactory,
                () -> uomQuery.summariesOf(List.of(first, second, third, unknown)));

        assertThat(counted.result()).containsOnlyKeys(first, second, third);
        assertThat(counted.result().get(first).code().value()).isEqualTo(firstCode);
        assertThat(counted.result().get(first).name()).isEqualTo("Unit one");
        assertThat(counted.statements()).as("one IN query for four ids").isEqualTo(1);
        assertThat(StatementCount.of(entityManagerFactory, () -> uomQuery.summariesOf(List.of())).statements())
                .as("no ids, no query").isZero();
    }
}
