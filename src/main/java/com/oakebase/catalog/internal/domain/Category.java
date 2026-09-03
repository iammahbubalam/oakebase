package com.oakebase.catalog.internal.domain;

import com.oakebase.platform.api.jpa.LifecycleEntity;
import com.oakebase.shared.Code;
import com.oakebase.shared.Text;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

/**
 * A grouping for products within one organization — not consumed cross-module, so unlike
 * {@code Uom} and {@code TaxCode} there is no published {@code api/query} for it (plan 05's "API
 * surface" names only {@code ProductQuery}, {@code UomConverter}, {@code TaxCodeQuery} and
 * {@code PriceQuery}). {@code Product} validates a category reference through
 * {@code CategoryRepository} directly, in the same module.
 */
@Entity
@Table(name = "category", schema = "catalog")
public class Category extends LifecycleEntity {

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "description", length = 500)
    private String description;

    protected Category() {
    }

    private Category(UUID organizationId, Code code, String name, String description) {
        super(code);
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        apply(name, description);
    }

    /** @param organizationId an organization the caller has already confirmed exists and is active */
    public static Category create(UUID organizationId, Code code, String name, String description) {
        return new Category(organizationId, code, name, description);
    }

    public void update(String name, String description) {
        requireActive();
        apply(name, description);
    }

    private void apply(String name, String description) {
        this.name = Text.required(name, "name");
        this.description = Text.trimToNull(description);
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

    @Override
    protected String describe() {
        return "category " + getCode();
    }
}
