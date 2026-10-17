package com.oakebase.customer.internal.domain;

import com.oakebase.customer.api.type.GeoPointSource;
import com.oakebase.platform.api.jpa.AuditableEntity;
import com.oakebase.shared.Address;
import com.oakebase.shared.AddressType;
import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;

import java.util.Objects;
import java.util.UUID;

/** One of a customer's addresses. Same shape as {@code SupplierAddress} — see its javadoc. */
@Entity
@Table(name = "customer_address", schema = "customer")
public class CustomerAddress extends AuditableEntity {

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "address_type", nullable = false, length = 20)
    private AddressType addressType;

    @Embedded
    private Address address;

    @Column(name = "is_default", nullable = false)
    private boolean isDefault;

    // The place on the map (core plan 31): all or nothing, mirrored by the table's CHECKs. Changed only by
    // placePoint / clearPoint - never by update(), so editing the text of an address cannot erase it.
    @Column(name = "latitude", precision = 9, scale = 6)
    private BigDecimal latitude;

    @Column(name = "longitude", precision = 9, scale = 6)
    private BigDecimal longitude;

    @Enumerated(EnumType.STRING)
    @Column(name = "point_source", length = 10)
    private GeoPointSource pointSource;

    @Column(name = "point_accuracy_m", precision = 8, scale = 1)
    private BigDecimal pointAccuracyMeters;

    @Column(name = "point_set_at")
    private Instant pointSetAt;

    @Column(name = "point_set_by")
    private UUID pointSetBy;

    protected CustomerAddress() {
    }

    private CustomerAddress(UUID customerId, AddressType addressType, Address address,
                            boolean isDefault) {
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        apply(addressType, address, isDefault);
    }

    /** @param customerId a customer the caller has already confirmed belongs to their organization */
    public static CustomerAddress create(UUID customerId, AddressType addressType, Address address,
                                         boolean isDefault) {
        return new CustomerAddress(customerId, addressType, address, isDefault);
    }

    public void update(AddressType addressType, Address address, boolean isDefault) {
        apply(addressType, address, isDefault);
    }

    /**
     * Saves where this address is on the map, replacing any earlier point. {@code accuracyMeters} is what the
     * phone reported, or {@code null} for a typed, picked or pasted point.
     *
     * @throws com.oakebase.platform.api.error.DomainException {@code CUSTOMER.GEO_POINT_INVALID}
     *         for an impossible accuracy (a bad point never gets this far: {@link GeoPoint} refuses it)
     */
    public void placePoint(GeoPoint point, GeoPointSource source, BigDecimal accuracyMeters,
                           UUID setBy, Instant setAt) {
        Objects.requireNonNull(point, "point");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(setAt, "setAt");
        this.pointAccuracyMeters = GeoPoint.accuracy(accuracyMeters);
        this.latitude = point.latitude();
        this.longitude = point.longitude();
        this.pointSource = source;
        this.pointSetAt = setAt;
        this.pointSetBy = setBy;
    }

    /** Forgets the point. A no-op when there is none. */
    public void clearPoint() {
        this.latitude = null;
        this.longitude = null;
        this.pointSource = null;
        this.pointAccuracyMeters = null;
        this.pointSetAt = null;
        this.pointSetBy = null;
    }

    public boolean hasPoint() {
        return latitude != null;
    }

    public @Nullable GeoPoint getPoint() {
        return hasPoint() ? new GeoPoint(latitude, longitude) : null;
    }

    public @Nullable GeoPointSource getPointSource() {
        return pointSource;
    }

    public @Nullable BigDecimal getPointAccuracyMeters() {
        return pointAccuracyMeters;
    }

    public @Nullable Instant getPointSetAt() {
        return pointSetAt;
    }

    public @Nullable UUID getPointSetBy() {
        return pointSetBy;
    }

    private void apply(AddressType addressType, Address address, boolean isDefault) {
        this.addressType = Objects.requireNonNull(addressType, "addressType");
        this.address = address == null ? Address.empty() : address;
        this.isDefault = isDefault;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public AddressType getAddressType() {
        return addressType;
    }

    public Address getAddress() {
        return address;
    }

    public boolean isDefault() {
        return isDefault;
    }
}
