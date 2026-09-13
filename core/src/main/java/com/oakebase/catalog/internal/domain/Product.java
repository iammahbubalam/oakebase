package com.oakebase.catalog.internal.domain;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.jpa.LifecycleEntity;
import com.oakebase.shared.Code;
import com.oakebase.shared.Text;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.oakebase.catalog.internal.error.CatalogError.PRODUCT_SHELF_LIFE_REQUIRED;

/**
 * A sellable thing — milk, ghee, furniture, hand wash. Deliberately not specialized per kind: a
 * fixed column per product type would mean most columns empty for any given row, growing forever
 * as new kinds arrive. What most distribution goods actually share is real columns; whatever is
 * genuinely category-specific and purely descriptive lives in {@link #attributes}. See plan 05's
 * "Why, and what's already decided".
 *
 * <p><strong>{@code parentProductId} is not validated here.</strong> "Same organization" and "one
 * level deep" both need a repository to check another {@code Product} row, and an aggregate may
 * not reach into one — {@link com.oakebase.catalog.internal.service.ProductService}
 * does it, the same way {@code RoleAssignmentService} checks a role's organization against its
 * assignment's.
 */
@Entity
@Table(name = "product", schema = "catalog")
public class Product extends LifecycleEntity {

    /** Matches the database CHECK exactly — two uppercase letters, ISO 3166-1 alpha-2 shaped. */
    private static final Pattern COUNTRY_CODE = Pattern.compile("^[A-Z]{2}$");

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "description", length = 2000)
    private String description;

    @Column(name = "category_id")
    private UUID categoryId;

    @Column(name = "base_uom_id", nullable = false)
    private UUID baseUomId;

    @Column(name = "tax_code_id")
    private UUID taxCodeId;

    @Column(name = "parent_product_id")
    private UUID parentProductId;

    @Column(name = "brand", length = 100)
    private String brand;

    @Column(name = "barcode", length = 64)
    private String barcode;

    @Column(name = "manufacturer", length = 200)
    private String manufacturer;

    @Column(name = "net_weight", precision = 19, scale = 6)
    private BigDecimal netWeight;

    @Column(name = "pack_size", length = 50)
    private String packSize;

    @Column(name = "country_of_origin", length = 2)
    private String countryOfOrigin;

    @Column(name = "reorder_point", precision = 19, scale = 6)
    private BigDecimal reorderPoint;

    /**
     * Genuinely opaque: never inspected or validated by this class or {@code ProductService}. The
     * one place in this schema JSONB is deliberate rather than a shortcut — see plan 05.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "attributes", nullable = false)
    private Map<String, Object> attributes = new HashMap<>();

    @Column(name = "is_batch_tracked", nullable = false)
    private boolean batchTracked;

    @Column(name = "shelf_life_days")
    private Integer shelfLifeDays;

    protected Product() {
    }

    private Product(UUID organizationId, Code code, String name, String description,
                    UUID categoryId, UUID baseUomId, UUID taxCodeId, UUID parentProductId,
                    String brand, String barcode, String manufacturer, BigDecimal netWeight,
                    String packSize, String countryOfOrigin, BigDecimal reorderPoint,
                    Map<String, Object> attributes, boolean batchTracked, Integer shelfLifeDays) {
        super(code);
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        apply(name, description, categoryId, baseUomId, taxCodeId, parentProductId, brand,
                barcode, manufacturer, netWeight, packSize, countryOfOrigin, reorderPoint,
                attributes, batchTracked, shelfLifeDays);
    }

    /**
     * @param organizationId an organization the caller has already confirmed exists and is active
     * @param categoryId     a category the caller has already confirmed belongs to this
     *                       organization and is active, or {@code null}
     * @param baseUomId      a unit of measure the caller has already confirmed is active
     * @param taxCodeId      a tax code the caller has already confirmed is active, or {@code null}
     * @param parentProductId a product the caller has already confirmed belongs to this
     *                       organization and does not itself have a parent, or {@code null}
     */
    public static Product create(UUID organizationId, Code code, String name, String description,
                                 UUID categoryId, UUID baseUomId, UUID taxCodeId,
                                 UUID parentProductId, String brand, String barcode,
                                 String manufacturer, BigDecimal netWeight, String packSize,
                                 String countryOfOrigin, BigDecimal reorderPoint,
                                 Map<String, Object> attributes, boolean batchTracked,
                                 Integer shelfLifeDays) {
        return new Product(organizationId, code, name, description, categoryId, baseUomId,
                taxCodeId, parentProductId, brand, barcode, manufacturer, netWeight, packSize,
                countryOfOrigin, reorderPoint, attributes, batchTracked, shelfLifeDays);
    }

    /** Everything a product may change. {@code code} and {@code organizationId} are absent. */
    public void update(String name, String description, UUID categoryId, UUID baseUomId,
                       UUID taxCodeId, UUID parentProductId, String brand, String barcode,
                       String manufacturer, BigDecimal netWeight, String packSize,
                       String countryOfOrigin, BigDecimal reorderPoint,
                       Map<String, Object> attributes, boolean batchTracked,
                       Integer shelfLifeDays) {
        requireActive();
        apply(name, description, categoryId, baseUomId, taxCodeId, parentProductId, brand,
                barcode, manufacturer, netWeight, packSize, countryOfOrigin, reorderPoint,
                attributes, batchTracked, shelfLifeDays);
    }

    private void apply(String name, String description, UUID categoryId, UUID baseUomId,
                       UUID taxCodeId, UUID parentProductId, String brand, String barcode,
                       String manufacturer, BigDecimal netWeight, String packSize,
                       String countryOfOrigin, BigDecimal reorderPoint,
                       Map<String, Object> attributes, boolean batchTracked,
                       Integer shelfLifeDays) {
        this.name = Text.required(name, "name");
        this.description = Text.trimToNull(description);
        this.categoryId = categoryId;
        this.baseUomId = Objects.requireNonNull(baseUomId, "baseUomId");
        this.taxCodeId = taxCodeId;
        this.parentProductId = parentProductId;
        this.brand = Text.trimToNull(brand);
        this.barcode = Text.trimToNull(barcode);
        this.manufacturer = Text.trimToNull(manufacturer);
        this.netWeight = requirePositiveIfPresent(netWeight, "netWeight");
        this.packSize = Text.trimToNull(packSize);
        this.countryOfOrigin = requireCountryCodeIfPresent(Text.trimToNull(countryOfOrigin));
        this.reorderPoint = requireNotNegativeIfPresent(reorderPoint, "reorderPoint");
        this.attributes = attributes == null ? new HashMap<>() : attributes;
        this.batchTracked = batchTracked;
        this.shelfLifeDays = shelfLifeDays;

        // Belt and braces with the database CHECK, same reasoning as TaxCode's rate bound: the
        // aggregate gives a clean domain error, the constraint catches any path that bypasses it.
        if (batchTracked && shelfLifeDays == null) {
            throw new DomainException(PRODUCT_SHELF_LIFE_REQUIRED,
                    describe() + " is batch-tracked and must declare a shelf life in days");
        }
    }

    // Belt and braces with the database CHECK for each, same reasoning as the shelf-life guard
    // above: without these, bad input reached the CHECK constraint first and surfaced as a generic
    // 409 with a message describing a different failure entirely, rather than the specific 400 a
    // caller needs to fix the request.

    private static BigDecimal requirePositiveIfPresent(BigDecimal value, String field) {
        if (value != null && value.compareTo(BigDecimal.ZERO) <= 0) {
            throw new DomainException(CommonError.VALIDATION_FAILED,
                    field + " must be positive, was " + value);
        }
        return value;
    }

    private static BigDecimal requireNotNegativeIfPresent(BigDecimal value, String field) {
        if (value != null && value.compareTo(BigDecimal.ZERO) < 0) {
            throw new DomainException(CommonError.VALIDATION_FAILED,
                    field + " must not be negative, was " + value);
        }
        return value;
    }

    private static String requireCountryCodeIfPresent(String countryOfOrigin) {
        if (countryOfOrigin != null && !COUNTRY_CODE.matcher(countryOfOrigin).matches()) {
            throw new DomainException(CommonError.VALIDATION_FAILED,
                    "countryOfOrigin must be two uppercase letters, was " + countryOfOrigin);
        }
        return countryOfOrigin;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public UUID getBaseUomId() {
        return baseUomId;
    }

    public UUID getTaxCodeId() {
        return taxCodeId;
    }

    public UUID getParentProductId() {
        return parentProductId;
    }

    public String getBrand() {
        return brand;
    }

    public String getBarcode() {
        return barcode;
    }

    public String getManufacturer() {
        return manufacturer;
    }

    public BigDecimal getNetWeight() {
        return netWeight;
    }

    public String getPackSize() {
        return packSize;
    }

    public String getCountryOfOrigin() {
        return countryOfOrigin;
    }

    public BigDecimal getReorderPoint() {
        return reorderPoint;
    }

    public Map<String, Object> getAttributes() {
        return attributes;
    }

    public boolean isBatchTracked() {
        return batchTracked;
    }

    public Integer getShelfLifeDays() {
        return shelfLifeDays;
    }

    @Override
    protected String describe() {
        return "product " + getCode();
    }
}
