package com.oakebase.sales.internal.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A customer's own selling price for one product in one unit, in force from {@link #effectiveFrom}
 * until a newer row for the same (customer, product, unit) takes over (plan 16). Append-only: a
 * price change is a new row, never an edit, so what a price was on any past day stays answerable
 * and nothing already priced is touched.
 */
@Entity
@Table(name = "customer_price", schema = "sales")
public class CustomerPrice {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "uom_id", nullable = false, updatable = false)
    private UUID uomId;

    @Column(name = "unit_price", nullable = false, updatable = false)
    private BigDecimal unitPrice;

    @Column(name = "effective_from", nullable = false, updatable = false)
    private Instant effectiveFrom;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    protected CustomerPrice() {
    }

    private CustomerPrice(UUID organizationId, UUID customerId, UUID productId, UUID uomId,
                          BigDecimal unitPrice, Instant effectiveFrom, UUID createdBy) {
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        this.productId = Objects.requireNonNull(productId, "productId");
        this.uomId = Objects.requireNonNull(uomId, "uomId");
        this.unitPrice = Amounts.requireNonNegative(unitPrice, "unitPrice");
        this.effectiveFrom = Objects.requireNonNull(effectiveFrom, "effectiveFrom");
        this.createdBy = createdBy;
    }

    public static CustomerPrice set(UUID organizationId, UUID customerId, UUID productId, UUID uomId,
                                    BigDecimal unitPrice, Instant effectiveFrom, UUID createdBy) {
        return new CustomerPrice(organizationId, customerId, productId, uomId, unitPrice, effectiveFrom,
                createdBy);
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public UUID getProductId() {
        return productId;
    }

    public UUID getUomId() {
        return uomId;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public Instant getEffectiveFrom() {
        return effectiveFrom;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof CustomerPrice that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return CustomerPrice.class.hashCode();
    }
}
