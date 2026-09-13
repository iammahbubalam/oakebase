package com.oakebase.catalog.internal.domain;

import com.oakebase.platform.api.jpa.AuditableEntity;
import com.oakebase.platform.api.jpa.LifecycleEntity;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.error.CommonError;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/**
 * One current price per product per organization. No date-effective tiers, no customer-group,
 * quantity-tier or quality-grade pricing — deliberately deferred, not designed for; see
 * {@code V6__catalog.sql}'s comment on this table.
 *
 * <p>Extends {@link AuditableEntity}, not {@link LifecycleEntity}: a price has no {@code code} and
 * no archive/activate lifecycle of its own — deleting the row (by deleting the product, via
 * {@code ON DELETE CASCADE}) is the only way it goes away. It still carries a full audit trail and
 * {@code @Version}, because unlike {@link UomConversion} this row is genuinely updated in place —
 * that is the whole point of the upsert.
 */
@Entity
@Table(name = "price_list", schema = "catalog")
public class PriceList extends AuditableEntity {

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "price", nullable = false, precision = 19, scale = 4)
    private BigDecimal price;

    protected PriceList() {
    }

    private PriceList(UUID organizationId, UUID productId, BigDecimal price) {
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.productId = Objects.requireNonNull(productId, "productId");
        setPrice(price);
    }

    /**
     * @param organizationId an organization the caller has already confirmed exists and is active
     * @param productId      a product the caller has already confirmed belongs to this organization
     */
    public static PriceList create(UUID organizationId, UUID productId, BigDecimal price) {
        return new PriceList(organizationId, productId, price);
    }

    public void reprice(BigDecimal price) {
        setPrice(price);
    }

    private void setPrice(BigDecimal price) {
        this.price = requireValid(price);
    }

    /**
     * Public and static so {@code PriceListService} can validate a price <em>before</em> it takes
     * the race-safe native-insert path — see {@code PriceListService.set} — which bypasses this
     * constructor entirely and would otherwise let unvalidated input reach the database on that
     * one path.
     */
    public static BigDecimal requireValid(BigDecimal price) {
        Objects.requireNonNull(price, "price");
        // Belt and braces with the database CHECK, same reasoning as TaxCode's rate bound.
        if (price.compareTo(BigDecimal.ZERO) < 0) {
            throw new DomainException(CommonError.VALIDATION_FAILED,
                    "price must not be negative, was " + price);
        }
        // NUMERIC(19,4) silently rounds a finer scale on insert — the row would then disagree with
        // the value just echoed back in the response. Rejecting is honest; rounding here would be
        // guessing which direction the caller wanted.
        if (price.scale() > 4) {
            throw new DomainException(CommonError.VALIDATION_FAILED,
                    "price supports at most 4 decimal places, was " + price);
        }
        return price;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public UUID getProductId() {
        return productId;
    }

    public BigDecimal getPrice() {
        return price;
    }
}
