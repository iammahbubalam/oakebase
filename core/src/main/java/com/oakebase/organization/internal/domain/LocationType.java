package com.oakebase.organization.internal.domain;

import com.oakebase.organization.api.type.LocationCapability;
import com.oakebase.organization.internal.error.OrganizationError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.jpa.LifecycleEntity;
import com.oakebase.shared.Code;
import com.oakebase.shared.Text;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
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
 * The business's own word for a kind of location — Store, Warehouse, Showroom, Back room (core plan 25) —
 * and the capabilities a new location of that kind starts with.
 *
 * <p>A <strong>system</strong> type has no organization: seeded by {@code V3}, shared by every company,
 * read-only. A company adds its own. Code never branches on a type's code (rule 20): what a type carries
 * is only its default capabilities, which are <em>copied</em> onto a location when it is created —
 * editing a type later never changes locations that already exist.
 */
@Entity
@Table(name = "location_type", schema = "organization")
public class LocationType extends LifecycleEntity {

    @Column(name = "organization_id", updatable = false)
    private UUID organizationId;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    /**
     * Lazy, loaded by an explicit fetch join where needed: an eager collection is an N+1 on every
     * {@code findAllById} (guide §6.2).
     */
    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(
            name = "location_type_capability", schema = "organization",
            joinColumns = @JoinColumn(name = "location_type_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "capability", nullable = false, length = 20)
    private Set<LocationCapability> capabilities = new HashSet<>();

    protected LocationType() {
    }

    private LocationType(UUID organizationId, Code code, String name, Collection<LocationCapability> capabilities) {
        super(code);
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        apply(name, capabilities);
    }

    /** A type of one company's own. System types are seeded by SQL, never built here. */
    public static LocationType forCompany(UUID organizationId, Code code, String name,
                                          Collection<LocationCapability> capabilities) {
        return new LocationType(organizationId, code, name, capabilities);
    }

    public void update(String name, Collection<LocationCapability> capabilities) {
        requireNotSystem();
        requireActive();
        apply(name, capabilities);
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

    private void requireNotSystem() {
        if (isSystem()) {
            throw new DomainException(OrganizationError.LOCATION_TYPE_IS_SYSTEM,
                    describe() + " is a system type shared by every company");
        }
    }

    private void apply(String name, Collection<LocationCapability> capabilities) {
        this.name = Text.required(name, "name");
        // A new set rather than clear()+addAll(), the shape Hibernate tracks predictably (see identity.Role).
        this.capabilities = capabilities == null || capabilities.isEmpty()
                ? new HashSet<>() : new HashSet<>(EnumSet.copyOf(capabilities));
    }

    public @Nullable UUID getOrganizationId() {
        return organizationId;
    }

    public boolean isSystem() {
        return organizationId == null;
    }

    public String getName() {
        return name;
    }

    /** Unmodifiable. Initializes the lazy collection: call inside the transaction that loaded the type. */
    public Set<LocationCapability> getCapabilities() {
        return Set.copyOf(capabilities);
    }

    @Override
    protected String describe() {
        return "location type " + getCode();
    }
}
