package com.oakebase.catalog.internal.domain;

import com.oakebase.platform.api.error.DomainException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

import static com.oakebase.catalog.internal.error.CatalogError.CONVERSION_FACTOR_NOT_POSITIVE;
import static com.oakebase.catalog.internal.error.CatalogError.CONVERSION_SAME_UNIT;

/**
 * How many of one unit make one of another, for a single product — a case is not the same count
 * for every SKU (12-pack milk vs. 24-pack juice), so the factor belongs to the product, not to the
 * pair of units in the abstract.
 *
 * <p>No {@code AuditableEntity}/{@code LifecycleEntity}: create and delete only, the same shape as
 * {@code identity.RoleAssignment} — see there for why a row that is never updated carries no
 * {@code updated_at} and no {@code @Version}.
 */
@Entity
@Table(name = "uom_conversion", schema = "catalog")
public class UomConversion {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "from_uom_id", nullable = false, updatable = false)
    private UUID fromUomId;

    @Column(name = "to_uom_id", nullable = false, updatable = false)
    private UUID toUomId;

    @Column(name = "factor", nullable = false, precision = 19, scale = 6, updatable = false)
    private BigDecimal factor;

    protected UomConversion() {
    }

    private UomConversion(UUID productId, UUID fromUomId, UUID toUomId, BigDecimal factor) {
        this.productId = Objects.requireNonNull(productId, "productId");
        this.fromUomId = Objects.requireNonNull(fromUomId, "fromUomId");
        this.toUomId = Objects.requireNonNull(toUomId, "toUomId");
        Objects.requireNonNull(factor, "factor");
        if (factor.compareTo(BigDecimal.ZERO) <= 0) {
            throw new DomainException(CONVERSION_FACTOR_NOT_POSITIVE,
                    "conversion factor must be positive, was " + factor);
        }
        if (fromUomId.equals(toUomId)) {
            throw new DomainException(CONVERSION_SAME_UNIT,
                    "a conversion must be between two different units");
        }
        this.factor = factor;
    }

    /**
     * @param productId the product the caller has already confirmed exists and is active
     * @param fromUomId a unit the caller has already confirmed is active
     * @param toUomId   a unit the caller has already confirmed is active
     */
    public static UomConversion create(UUID productId, UUID fromUomId, UUID toUomId, BigDecimal factor) {
        return new UomConversion(productId, fromUomId, toUomId, factor);
    }

    public UUID getId() {
        return id;
    }

    public UUID getProductId() {
        return productId;
    }

    public UUID getFromUomId() {
        return fromUomId;
    }

    public UUID getToUomId() {
        return toUomId;
    }

    public BigDecimal getFactor() {
        return factor;
    }

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof UomConversion that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return UomConversion.class.hashCode();
    }

    @Override
    public String toString() {
        return "UomConversion[product=" + productId + " " + fromUomId + "->" + toUomId
                + " x" + factor + "]";
    }
}
