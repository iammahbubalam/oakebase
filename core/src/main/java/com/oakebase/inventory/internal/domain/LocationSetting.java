package com.oakebase.inventory.internal.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * What inventory decides per location (core plan 25), kept in inventory's own schema so {@code organization}
 * stays small. A location with no row has the defaults - today only "negative stock is not allowed".
 *
 * <p>Its id <em>is</em> the {@code organization.location} id: a plain uuid with no constraint, because it
 * points into another module's schema (rule 4). Keyed by it rather than by a generated id of its own, so
 * there can be at most one row per location.
 */
@Entity
@Table(name = "location_setting", schema = "inventory")
public class LocationSetting {

    @Id
    @Column(name = "location_id", nullable = false, updatable = false)
    private UUID locationId;

    /** Default deny. A collection point receiving before the paperwork catches up may be switched on. */
    @Column(name = "allow_negative_stock", nullable = false)
    private boolean allowNegativeStock;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected LocationSetting() {
    }

    private LocationSetting(UUID locationId, boolean allowNegativeStock) {
        this.locationId = Objects.requireNonNull(locationId, "locationId");
        this.allowNegativeStock = allowNegativeStock;
    }

    public static LocationSetting of(UUID locationId, boolean allowNegativeStock) {
        return new LocationSetting(locationId, allowNegativeStock);
    }

    public void change(boolean allowNegativeStock) {
        this.allowNegativeStock = allowNegativeStock;
    }

    public UUID getLocationId() {
        return locationId;
    }

    public boolean isAllowNegativeStock() {
        return allowNegativeStock;
    }

    public long getVersion() {
        return version;
    }
}
