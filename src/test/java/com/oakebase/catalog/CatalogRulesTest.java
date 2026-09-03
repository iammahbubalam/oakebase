package com.oakebase.catalog;

import com.oakebase.catalog.internal.domain.Category;
import com.oakebase.catalog.internal.domain.PriceList;
import com.oakebase.catalog.internal.domain.Product;
import com.oakebase.catalog.internal.domain.TaxCode;
import com.oakebase.catalog.internal.domain.Uom;
import com.oakebase.catalog.internal.domain.UomConversion;
import com.oakebase.catalog.internal.error.CatalogError;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.shared.Code;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Aggregate invariants, with no database and no Spring — see {@code OrganizationRulesTest} for why
 * this is the fast loop: the rules live in the aggregates, not the services.
 *
 * <p>Cross-aggregate rules — a category belongs to this organization, a parent has no parent of its
 * own — are not here. They need a repository, so they live in {@code ProductService} and are
 * exercised by {@code CatalogApiIT} instead.
 */
@DisplayName("catalog aggregates")
class CatalogRulesTest {

    private static final UUID SOME_ORG = UUID.randomUUID();

    private static Uom aUom() {
        return Uom.create(Code.of("KG"), "Kilogram");
    }

    private static TaxCode aTaxCode(BigDecimal rate) {
        return TaxCode.create(Code.of("VAT15"), "Standard VAT", rate, false, null, null);
    }

    private static Product aProduct(UUID baseUomId, boolean batchTracked, Integer shelfLifeDays) {
        return Product.create(SOME_ORG, Code.of("MILK1L"), "Milk 1L", null, null, baseUomId, null,
                null, null, null, null, null, null, null, null, null, batchTracked, shelfLifeDays);
    }

    @Nested
    @DisplayName("Uom")
    class UomRules {

        @Test
        @DisplayName("requires a code and a name")
        void required() {
            assertThatThrownBy(() -> Uom.create(null, "Kilogram"))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> Uom.create(Code.of("KG"), " "))
                    .hasMessageContaining("name");
        }

        @Test
        @DisplayName("archive then activate round-trips, and archived is read-only")
        void lifecycle() {
            Uom uom = aUom();

            uom.archive();
            assertThat(uom.isActive()).isFalse();
            assertThatThrownBy(() -> uom.update("Kilo"))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.ARCHIVED);

            uom.activate();
            assertThat(uom.isActive()).isTrue();
            uom.update("Kilo");
            assertThat(uom.getName()).isEqualTo("Kilo");
        }
    }

    @Nested
    @DisplayName("TaxCode")
    class TaxCodeRules {

        @Test
        @DisplayName("accepts the boundary rates, 0 and 100")
        void boundaryRatesAccepted() {
            assertThat(aTaxCode(BigDecimal.ZERO).getRate()).isEqualByComparingTo("0");
            assertThat(aTaxCode(new BigDecimal("100")).getRate()).isEqualByComparingTo("100");
        }

        @Test
        @DisplayName("rejects a rate outside 0-100")
        void rejectsOutOfBoundRate() {
            assertThatThrownBy(() -> aTaxCode(new BigDecimal("-1")))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.VALIDATION_FAILED);

            assertThatThrownBy(() -> aTaxCode(new BigDecimal("100.01")))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.VALIDATION_FAILED);
        }
    }

    @Nested
    @DisplayName("Category")
    class CategoryRules {

        @Test
        @DisplayName("requires an organization and a name")
        void required() {
            assertThatThrownBy(() -> Category.create(null, Code.of("DAIRY"), "n", null))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> Category.create(SOME_ORG, Code.of("DAIRY"), " ", null))
                    .hasMessageContaining("name");
        }

        @Test
        @DisplayName("a blank description is stored as absent")
        void blankDescriptionIsNull() {
            assertThat(Category.create(SOME_ORG, Code.of("DAIRY"), "n", "  ").getDescription())
                    .isNull();
        }
    }

    @Nested
    @DisplayName("Product")
    class ProductRules {

        private static final UUID SOME_UOM = UUID.randomUUID();

        @Test
        @DisplayName("requires an organization, a name and a base unit of measure")
        void required() {
            assertThatThrownBy(() -> Product.create(null, Code.of("P1"), "n", null, null,
                    SOME_UOM, null, null, null, null, null, null, null, null, null, null, false, null))
                    .isInstanceOf(NullPointerException.class);

            assertThatThrownBy(() -> aProduct(null, false, null))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessageContaining("baseUomId");
        }

        @Test
        @DisplayName("batch-tracked without a shelf life is refused")
        void batchTrackedRequiresShelfLife() {
            assertThatThrownBy(() -> aProduct(SOME_UOM, true, null))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CatalogError.PRODUCT_SHELF_LIFE_REQUIRED);
        }

        @Test
        @DisplayName("batch-tracked with a shelf life is accepted")
        void batchTrackedWithShelfLife() {
            Product product = aProduct(SOME_UOM, true, 21);
            assertThat(product.isBatchTracked()).isTrue();
            assertThat(product.getShelfLifeDays()).isEqualTo(21);
        }

        @Test
        @DisplayName("attributes default to an empty map, never null")
        void attributesNeverNull() {
            assertThat(aProduct(SOME_UOM, false, null).getAttributes()).isNotNull().isEmpty();
        }

        @Test
        @DisplayName("attributes are stored exactly as given, never inspected")
        void attributesRoundTrip() {
            Map<String, Object> attributes = Map.of("fatContentPercent", 3.5, "flavour", "plain");
            Product product = Product.create(SOME_ORG, Code.of("MILK1L"), "n", null, null,
                    SOME_UOM, null, null, null, null, null, null, null, null, null,
                    attributes, false, null);

            assertThat(product.getAttributes()).isEqualTo(attributes);
        }

        @Test
        @DisplayName("archived is read-only, same as every other master-data entity")
        void archivedIsReadOnly() {
            Product product = aProduct(SOME_UOM, false, null);
            product.archive();

            assertThatThrownBy(() -> product.update("New name", null, null, SOME_UOM, null, null,
                    null, null, null, null, null, null, null, null, false, null))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.ARCHIVED);
        }

        @Test
        @DisplayName("net weight must be strictly positive when present")
        void netWeightMustBePositive() {
            assertThatThrownBy(() -> Product.create(SOME_ORG, Code.of("P1"), "n", null, null,
                    SOME_UOM, null, null, null, null, null, BigDecimal.ZERO, null, null, null,
                    null, false, null))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.VALIDATION_FAILED);

            assertThatThrownBy(() -> Product.create(SOME_ORG, Code.of("P1"), "n", null, null,
                    SOME_UOM, null, null, null, null, null, new BigDecimal("-1"), null, null, null,
                    null, false, null))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.VALIDATION_FAILED);
        }

        @Test
        @DisplayName("reorder point must not be negative, but zero is fine")
        void reorderPointMustNotBeNegative() {
            assertThatThrownBy(() -> Product.create(SOME_ORG, Code.of("P1"), "n", null, null,
                    SOME_UOM, null, null, null, null, null, null, null, null,
                    new BigDecimal("-1"), null, false, null))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.VALIDATION_FAILED);

            assertThat(Product.create(SOME_ORG, Code.of("P1"), "n", null, null, SOME_UOM, null,
                    null, null, null, null, null, null, null, BigDecimal.ZERO, null, false, null)
                    .getReorderPoint()).isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("country of origin must be two uppercase letters when present")
        void countryOfOriginMustBeTwoUppercaseLetters() {
            assertThatThrownBy(() -> Product.create(SOME_ORG, Code.of("P1"), "n", null, null,
                    SOME_UOM, null, null, null, null, null, null, null, "bd", null, null, false,
                    null))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.VALIDATION_FAILED);

            assertThatThrownBy(() -> Product.create(SOME_ORG, Code.of("P1"), "n", null, null,
                    SOME_UOM, null, null, null, null, null, null, null, "BGD", null, null, false,
                    null))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.VALIDATION_FAILED);

            assertThat(Product.create(SOME_ORG, Code.of("P1"), "n", null, null, SOME_UOM, null,
                    null, null, null, null, null, null, "BD", null, null, false, null)
                    .getCountryOfOrigin()).isEqualTo("BD");
        }
    }

    @Nested
    @DisplayName("UomConversion")
    class UomConversionRules {

        private static final UUID PRODUCT = UUID.randomUUID();
        private static final UUID KG = UUID.randomUUID();
        private static final UUID G = UUID.randomUUID();

        @Test
        @DisplayName("a positive factor between two different units is accepted")
        void valid() {
            UomConversion conversion = UomConversion.create(PRODUCT, KG, G, new BigDecimal("1000"));
            assertThat(conversion.getFactor()).isEqualByComparingTo("1000");
        }

        @Test
        @DisplayName("a factor that is zero or negative is refused")
        void nonPositiveFactorRefused() {
            assertThatThrownBy(() -> UomConversion.create(PRODUCT, KG, G, BigDecimal.ZERO))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CatalogError.CONVERSION_FACTOR_NOT_POSITIVE);
            assertThatThrownBy(() -> UomConversion.create(PRODUCT, KG, G, new BigDecimal("-1")))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CatalogError.CONVERSION_FACTOR_NOT_POSITIVE);
        }

        @Test
        @DisplayName("the same unit on both sides is refused")
        void sameUnitRefused() {
            assertThatThrownBy(() -> UomConversion.create(PRODUCT, KG, KG, BigDecimal.ONE))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CatalogError.CONVERSION_SAME_UNIT);
        }
    }

    @Nested
    @DisplayName("PriceList")
    class PriceListRules {

        private static final UUID PRODUCT = UUID.randomUUID();

        @Test
        @DisplayName("a negative price is refused")
        void negativePriceRefused() {
            assertThatThrownBy(() -> PriceList.create(SOME_ORG, PRODUCT, new BigDecimal("-0.01")))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.VALIDATION_FAILED);
        }

        @Test
        @DisplayName("zero is a valid price — a free sample is not an error")
        void zeroIsValid() {
            assertThat(PriceList.create(SOME_ORG, PRODUCT, BigDecimal.ZERO).getPrice())
                    .isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("reprice changes the stored value")
        void reprice() {
            PriceList priceList = PriceList.create(SOME_ORG, PRODUCT, new BigDecimal("10.00"));
            priceList.reprice(new BigDecimal("12.50"));
            assertThat(priceList.getPrice()).isEqualByComparingTo("12.50");
        }
    }
}
