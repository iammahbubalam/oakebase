package com.oakebase.organization.api.view;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.oakebase.organization.api.type.LocationCapability;
import com.oakebase.organization.api.type.LocationUsage;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.shared.Address;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.UUID;

/**
 * @param typeCode            the business's own word (STORE, SHOWROOM…); null for the system location.
 *                            For display and filtering only — no rule may branch on it (rule 20).
 * @param operatedByOrgUnitId the org unit set on this location itself, if any
 * @param effectiveOrgUnitId  the org unit that answers for it: its own, else the nearest ancestor
 *                            location's, else null. This is what documents are stamped with.
 */
public record LocationView(
        UUID id,
        UUID organizationId,
        @Nullable UUID parentLocationId,
        LocationUsage usage,
        @Nullable UUID locationTypeId,
        @Nullable String typeCode,
        @Nullable UUID operatedByOrgUnitId,
        @Nullable UUID effectiveOrgUnitId,
        Code code,
        String name,
        Address address,
        @Nullable String phone,
        @Nullable String email,
        Set<LocationCapability> capabilities,
        LifecycleStatus status,
        long version) {

    /**
     * Which scope has authority over restructuring this location (rule 21): its parent location if it has one,
     * else the org unit that operates it, else the organization. One definition, here, for every module that
     * asks - changing what a location may do is never the location's own manager's call.
     */
    public ScopeRef container() {
        return containerOf(organizationId, parentLocationId, operatedByOrgUnitId);
    }

    /** The same rule for a location that does not exist yet (a create) or whose new place is being decided (a move). */
    public static ScopeRef containerOf(UUID organizationId, @Nullable UUID parentLocationId,
                                       @Nullable UUID operatedByOrgUnitId) {
        if (parentLocationId != null) {
            return ScopeRef.location(parentLocationId);
        }
        if (operatedByOrgUnitId != null) {
            return ScopeRef.orgUnit(operatedByOrgUnitId);
        }
        return ScopeRef.organization(organizationId);
    }

    /** A convenience for callers; not part of the wire shape (the view is also stored and replayed by idempotency). */
    public boolean can(LocationCapability capability) {
        return capabilities.contains(capability);
    }

    @JsonIgnore
    public boolean isSystem() {
        return usage != LocationUsage.INTERNAL;
    }
}
