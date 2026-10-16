package com.oakebase.organization.internal.service.command;

import com.oakebase.organization.api.type.LocationCapability;
import com.oakebase.shared.Address;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.UUID;

/**
 * A full replacement: every field states the value the location should have afterwards. The service
 * works out what actually changed, because a change of parent, org unit, type or capabilities needs
 * authority over the location's container and a change of name or contact details does not (rule 21).
 */
public record UpdateLocationCommand(
        String name,
        Address address,
        String phone,
        String email,
        @Nullable UUID parentLocationId,
        UUID locationTypeId,
        @Nullable UUID operatedByOrgUnitId,
        Set<LocationCapability> capabilities) {

    /** A public service method must not trust its caller's validation (guide 6.3): a null set would wipe every capability. */
    public UpdateLocationCommand {
        capabilities = Set.copyOf(java.util.Objects.requireNonNull(capabilities, "capabilities"));
    }
}
