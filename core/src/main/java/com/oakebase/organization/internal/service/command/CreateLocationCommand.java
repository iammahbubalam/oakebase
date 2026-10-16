package com.oakebase.organization.internal.service.command;

import com.oakebase.organization.api.type.LocationCapability;
import com.oakebase.shared.Address;
import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.UUID;

/**
 * @param operatedByOrgUnitId an existing org unit - or {@code newOrgUnit}, not both, or neither (a company
 *                            without org units never sets either)
 * @param newOrgUnit          creates the org unit that will operate this location in the same call, so a
 *                            one-shop company makes a shop in one step
 * @param capabilities        absent means the location type's defaults
 */
public record CreateLocationCommand(
        UUID organizationId,
        Code code,
        String name,
        @Nullable UUID parentLocationId,
        UUID locationTypeId,
        @Nullable UUID operatedByOrgUnitId,
        @Nullable NewOrgUnit newOrgUnit,
        @Nullable Set<LocationCapability> capabilities,
        Address address,
        String phone,
        String email) {

    /** @param parentOrgUnitId where the new org unit sits; null makes it a top-level unit */
    public record NewOrgUnit(String kind, Code code, String name, @Nullable UUID parentOrgUnitId) {
    }
}
