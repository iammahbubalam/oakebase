package com.oakebase.organization.internal.web.request;

import com.oakebase.organization.api.type.LocationCapability;
import com.oakebase.shared.Address;
import com.oakebase.shared.Code;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;
import java.util.UUID;

/**
 * @param operatedByOrgUnitId an existing org unit - or send {@code newOrgUnit} to create one in the same
 *                            call (a one-shop company makes a shop in one step); not both. A company that
 *                            uses no org units sends neither.
 * @param capabilities        absent means the location type's defaults
 */
public record CreateLocationRequest(
        @NotNull UUID organizationId,
        @NotNull Code code,
        @NotBlank @Size(max = 200) String name,
        UUID parentLocationId,
        @NotNull UUID locationTypeId,
        UUID operatedByOrgUnitId,
        @Valid NewOrgUnitRequest newOrgUnit,
        Set<LocationCapability> capabilities,
        @Valid Address address,
        @Size(max = 50) String phone,
        @Email @Size(max = 200) String email) {

    /** @param parentOrgUnitId where the new org unit sits; absent makes it a top-level unit */
    public record NewOrgUnitRequest(
            @NotBlank @Size(max = 30) String kind,
            @NotNull Code code,
            @NotBlank @Size(max = 200) String name,
            UUID parentOrgUnitId) {
    }
}
