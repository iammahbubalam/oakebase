package com.oakebase.organization.internal.domain;

import com.oakebase.organization.api.type.LocationCapability;
import com.oakebase.organization.api.type.LocationUsage;
import com.oakebase.organization.internal.error.OrganizationError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.jpa.LifecycleEntity;
import com.oakebase.shared.Address;
import com.oakebase.shared.Code;
import com.oakebase.shared.Text;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Where things physically are: a store and its back room, a distribution centre and its cold room, a
 * factory and its lines, an office (core plan 25). One tree, one table, in place of the separate branch
 * and warehouse tables this system started with.
 *
 * <p>What a location may <em>do</em> is its {@linkplain #getCapabilities() capabilities}, not its type:
 * a store sells, a warehouse that starts selling business-to-business just has {@code SELL} switched on.
 * Each module checks its own capability (rule 18). Stock can always leave a location, so switching
 * {@code HOLD_STOCK} off never strands stock.
 *
 * <p>A location is operated by an org unit (optional); its <em>effective</em> org unit — its own, else the
 * nearest ancestor's — is what documents are stamped with. That lookup walks the tree and so lives in the
 * repository, not here.
 *
 * <p>One location per organization is the system "In transit" location ({@link LocationUsage#TRANSIT}):
 * it holds stock between a transfer's dispatch and its receiving, stands alone (no parent, no org unit,
 * no type) and is never edited. Everything that needs another row — the parent and org unit are in the
 * same organization and active, no loop, not too deep — is the service's.
 */
@Entity
@Table(name = "location", schema = "organization")
public class Location extends LifecycleEntity {

    /** The fixed code of the system location; unique per organization like any location code. */
    public static final Code TRANSIT_CODE = Code.of("SYS-TRANSIT");

    /** Policy depth, counting the location itself. The database refuses 32 as a backstop. */
    public static final int MAX_DEPTH = 12;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "parent_location_id")
    private UUID parentLocationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "usage", nullable = false, updatable = false, length = 20)
    private LocationUsage usage;

    @Column(name = "location_type_id")
    private UUID locationTypeId;

    @Column(name = "operated_by_org_unit_id")
    private UUID operatedByOrgUnitId;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Embedded
    private Address address;

    @Column(name = "phone", length = 50)
    private String phone;

    @Column(name = "email", length = 200)
    private String email;

    /** Lazy, loaded by an explicit fetch join where needed — an eager collection is an N+1 (guide §6.2). */
    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(
            name = "location_capability", schema = "organization",
            joinColumns = @JoinColumn(name = "location_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "capability", nullable = false, length = 20)
    private Set<LocationCapability> capabilities = new HashSet<>();

    protected Location() {
    }

    private Location(UUID organizationId, Code code, String name, LocationUsage usage,
                     @Nullable UUID parentLocationId, @Nullable UUID locationTypeId,
                     @Nullable UUID operatedByOrgUnitId, Collection<LocationCapability> capabilities,
                     Address address, String phone, String email) {
        super(code);
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.usage = usage;
        this.parentLocationId = parentLocationId;
        this.locationTypeId = locationTypeId;
        this.operatedByOrgUnitId = operatedByOrgUnitId;
        this.name = Text.required(name, "name");
        this.capabilities = copyOf(capabilities);
        this.address = address == null ? Address.empty() : address;
        this.phone = Text.trimToNull(phone);
        this.email = Text.trimToNull(email);
    }

    /**
     * @param capabilities what this location may do - the caller passes the type's defaults unless it
     *                     was told otherwise
     */
    public static Location create(UUID organizationId, Code code, String name, @Nullable UUID parentLocationId,
                                  UUID locationTypeId, @Nullable UUID operatedByOrgUnitId,
                                  Collection<LocationCapability> capabilities,
                                  Address address, String phone, String email) {
        return new Location(organizationId, code, name, LocationUsage.INTERNAL, parentLocationId,
                Objects.requireNonNull(locationTypeId, "locationTypeId"), operatedByOrgUnitId, capabilities,
                address, phone, email);
    }

    /** The organization's "In transit" location — see the class comment. */
    public static Location transitFor(UUID organizationId) {
        return new Location(organizationId, TRANSIT_CODE, "In transit", LocationUsage.TRANSIT, null, null, null,
                Set.of(LocationCapability.HOLD_STOCK), null, null, null);
    }

    /** Name and contact details: the edits a location's own manager may make. */
    public void updateDetails(String name, Address address, String phone, String email) {
        requireEditable();
        this.name = Text.required(name, "name");
        this.address = address == null ? Address.empty() : address;
        this.phone = Text.trimToNull(phone);
        this.email = Text.trimToNull(email);
    }

    /**
     * Places the location under another (or at the top), and under another org unit (or none). Checked
     * here: it cannot be its own parent. Checked by the service: the loop through its descendants.
     */
    public void moveTo(@Nullable UUID newParentLocationId, @Nullable UUID newOperatedByOrgUnitId) {
        requireEditable();
        if (getId() != null && getId().equals(newParentLocationId)) {
            throw new DomainException(OrganizationError.LOCATION_PARENT_LOOP,
                    describe() + " cannot be placed inside itself");
        }
        this.parentLocationId = newParentLocationId;
        this.operatedByOrgUnitId = newOperatedByOrgUnitId;
    }

    public void retype(UUID newLocationTypeId) {
        requireEditable();
        this.locationTypeId = Objects.requireNonNull(newLocationTypeId, "locationTypeId");
    }

    public void switchCapabilities(Collection<LocationCapability> newCapabilities) {
        requireEditable();
        // A new set rather than clear()+addAll(), the shape Hibernate tracks predictably (see identity.Role).
        this.capabilities = copyOf(newCapabilities);
    }

    public boolean can(LocationCapability capability) {
        return capabilities.contains(capability);
    }

    @Override
    public void archive() {
        requireNotSystem();
        super.archive();
    }

    @Override
    public void activate() {
        requireNotSystem();
        super.activate();
    }

    private void requireEditable() {
        requireNotSystem();
        requireActive();
    }

    private void requireNotSystem() {
        if (isSystem()) {
            throw new DomainException(OrganizationError.LOCATION_IS_SYSTEM,
                    describe() + " is the system transit location");
        }
    }

    private static Set<LocationCapability> copyOf(Collection<LocationCapability> capabilities) {
        return capabilities == null || capabilities.isEmpty()
                ? new HashSet<>() : new HashSet<>(EnumSet.copyOf(capabilities));
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public @Nullable UUID getParentLocationId() {
        return parentLocationId;
    }

    public LocationUsage getUsage() {
        return usage;
    }

    public boolean isSystem() {
        return usage != LocationUsage.INTERNAL;
    }

    public @Nullable UUID getLocationTypeId() {
        return locationTypeId;
    }

    public @Nullable UUID getOperatedByOrgUnitId() {
        return operatedByOrgUnitId;
    }

    public String getName() {
        return name;
    }

    public Address getAddress() {
        return address == null ? Address.empty() : address;
    }

    public String getPhone() {
        return phone;
    }

    public String getEmail() {
        return email;
    }

    /** Unmodifiable. Initializes the lazy collection: call inside the transaction that loaded the location. */
    public Set<LocationCapability> getCapabilities() {
        return Set.copyOf(capabilities);
    }

    @Override
    protected String describe() {
        return "location " + getCode();
    }
}
