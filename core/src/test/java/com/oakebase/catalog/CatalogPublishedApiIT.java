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
import com.oakebase.support.UniqueCode;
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
        return UniqueCode.of(prefix);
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
        // a location's allow_negative_stock setting, where false is the strict one. See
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
        String firstCode = UniqueCode.of("S");
        UUID first = jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, ?, ?) RETURNING id",
                UUID.class, organization, firstCode, "Product one", activeUom);
        String secondCode = UniqueCode.of("S");
        UUID second = jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, ?, ?) RETURNING id",
                UUID.class, organization, secondCode, "Product two", activeUom);
        String thirdCode = UniqueCode.of("T");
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
    @DisplayName("baseUomsOf gives each existing product's base unit in one statement, drops unknown ids, and runs nothing for none (core plan 30)")
    void baseUomsOfProducts() {
        UUID otherUom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, ?) RETURNING id",
                UUID.class, UniqueCode.of("BU"), "Other unit");
        UUID first = jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, ?, ?) RETURNING id",
                UUID.class, organization, UniqueCode.of("BA"), "Product one", activeUom);
        UUID second = jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, ?, ?) RETURNING id",
                UUID.class, organization, UniqueCode.of("BA"), "Product two", otherUom);
        UUID unknown = UUID.randomUUID();

        StatementCount.Counted<Map<UUID, UUID>> counted = StatementCount.of(entityManagerFactory,
                () -> products.baseUomsOf(List.of(first, second, unknown, first)));

        assertThat(counted.result()).containsOnlyKeys(first, second);
        assertThat(counted.result().get(first)).isEqualTo(activeUom);
        assertThat(counted.result().get(second)).isEqualTo(otherUom);
        assertThat(counted.statements()).as("one IN query however many ids").isEqualTo(1);
        assertThat(StatementCount.of(entityManagerFactory, () -> products.baseUomsOf(List.of())).statements())
                .as("no ids, no query").isZero();
    }

    @Test
    @DisplayName("categoriesOf gives the category of each product that has one in one statement; products without one and unknown ids are absent; none runs nothing (core plan 43, X1c)")
    void categoriesOfProducts() {
        UUID dairy = jdbc.queryForObject("INSERT INTO catalog.category (organization_id, code, name) VALUES (?, ?, 'Dairy') RETURNING id",
                UUID.class, organization, UniqueCode.of("CA"));
        UUID other = jdbc.queryForObject("INSERT INTO catalog.category (organization_id, code, name) VALUES (?, ?, 'Other') RETURNING id",
                UUID.class, organization, UniqueCode.of("CB"));
        UUID milk = jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id, category_id) VALUES (?, ?, ?, ?, ?) RETURNING id",
                UUID.class, organization, UniqueCode.of("CM"), "Milk", activeUom, dairy);
        UUID salt = jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id, category_id) VALUES (?, ?, ?, ?, ?) RETURNING id",
                UUID.class, organization, UniqueCode.of("CS"), "Salt", activeUom, other);
        UUID uncategorised = jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, ?, ?) RETURNING id",
                UUID.class, organization, UniqueCode.of("CU"), "Loose", activeUom);

        StatementCount.Counted<Map<UUID, UUID>> counted = StatementCount.of(entityManagerFactory,
                () -> products.categoriesOf(List.of(milk, salt, uncategorised, UUID.randomUUID(), milk)));

        assertThat(counted.result()).containsOnlyKeys(milk, salt);
        assertThat(counted.result().get(milk)).isEqualTo(dairy);
        assertThat(counted.result().get(salt)).isEqualTo(other);
        assertThat(counted.statements()).as("one IN query however many ids").isEqualTo(1);
        assertThat(StatementCount.of(entityManagerFactory, () -> products.categoriesOf(List.of())).statements())
                .as("no ids, no query").isZero();
    }

    @Test
    @DisplayName("batchTrackedOf names the batch-tracked products among the ids in one statement; untracked and unknown ids are absent; none runs nothing (core plan 30)")
    void batchTrackedOfProducts() {
        UUID tracked = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days)
                VALUES (?, ?, 'Tracked', ?, true, 7) RETURNING id
                """, UUID.class, organization, UniqueCode.of("BT"), activeUom);
        UUID untracked = jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, ?, ?) RETURNING id",
                UUID.class, organization, UniqueCode.of("BT"), "Untracked", activeUom);

        StatementCount.Counted<java.util.Set<UUID>> counted = StatementCount.of(entityManagerFactory,
                () -> products.batchTrackedOf(List.of(tracked, untracked, UUID.randomUUID(), tracked)));

        assertThat(counted.result()).containsExactly(tracked);
        assertThat(counted.statements()).as("one IN query however many ids").isEqualTo(1);
        assertThat(StatementCount.of(entityManagerFactory, () -> products.batchTrackedOf(List.of())).statements())
                .as("no ids, no query").isZero();
    }

    @Test
    @DisplayName("convertAll gives exactly what convert gives for each quantity - direct, inverse, same unit - but looks the conversion up once (core plan 30)")
    void convertAllAgreesWithConvert() {
        UUID crate = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, ?) RETURNING id", UUID.class, UniqueCode.of("CA"), "Crate");
        UUID product = jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, ?, ?) RETURNING id",
                UUID.class, organization, UniqueCode.of("CV"), "Milk", activeUom);
        jdbc.update("INSERT INTO catalog.uom_conversion (product_id, from_uom_id, to_uom_id, factor) VALUES (?, ?, ?, 12)", product, crate, activeUom);
        List<java.math.BigDecimal> quantities = new java.util.ArrayList<>();
        for (int i = 1; i <= 20; i++) {
            quantities.add(new java.math.BigDecimal(i).divide(new java.math.BigDecimal("3"), 6, java.math.RoundingMode.HALF_UP));
        }

        for (UUID[] units : new UUID[][] {{crate, activeUom}, {activeUom, crate}, {activeUom, activeUom}}) {   // direct, inverse, same
            Map<java.math.BigDecimal, java.math.BigDecimal> all = uoms.convertAll(product, quantities, units[0], units[1]);
            assertThat(all).hasSize(20);
            for (java.math.BigDecimal quantity : quantities) {
                assertThat(all.get(quantity)).as("%s -> %s of %s", units[0], units[1], quantity)
                        .isEqualByComparingTo(uoms.convert(product, quantity, java.math.BigDecimal.ONE, units[0], units[1]).quantity());
            }
        }

        StatementCount.Counted<Map<java.math.BigDecimal, java.math.BigDecimal>> inverse = StatementCount.of(entityManagerFactory,
                () -> uoms.convertAll(product, quantities, activeUom, crate));
        assertThat(inverse.statements()).as("at most the direct lookup and the inverse lookup, for 20 quantities").isLessThanOrEqualTo(2);
        assertThat(StatementCount.of(entityManagerFactory, () -> uoms.convertAll(product, quantities, activeUom, activeUom)).statements())
                .as("the same unit needs no lookup").isZero();
        assertThat(StatementCount.of(entityManagerFactory, () -> uoms.convertAll(product, List.of(), crate, activeUom)).statements())
                .as("no quantities, no lookup").isZero();

        UUID unrelated = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, ?) RETURNING id", UUID.class, UniqueCode.of("UN"), "Unrelated");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> uoms.convertAll(product, quantities, unrelated, activeUom))
                .isInstanceOf(com.oakebase.platform.api.error.DomainException.class)
                .extracting(e -> ((com.oakebase.platform.api.error.DomainException) e).errorCode().code())
                .isEqualTo("PRODUCT.CONVERSION_NOT_DEFINED");
    }

    @Test
    @DisplayName("summariesOf names every id that exists in one statement, drops unknown ids, and runs nothing for none")
    void summariesOfUoms() {
        String firstCode = UniqueCode.of("S");
        UUID first = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, ?) RETURNING id",
                UUID.class, firstCode, "Unit one");
        String secondCode = UniqueCode.of("S");
        UUID second = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, ?) RETURNING id",
                UUID.class, secondCode, "Unit two");
        String thirdCode = UniqueCode.of("T");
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
