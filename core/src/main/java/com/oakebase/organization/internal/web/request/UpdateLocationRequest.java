package com.oakebase.organization.internal.web.request;

import com.oakebase.organization.api.type.LocationCapability;
import com.oakebase.shared.Address;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;
import java.util.UUID;

/**
 * A full replacement: send the value every field should have afterwards. Code and organization are absent
 * - a location never changes either. Changing the parent, org unit, type or capabilities is allowed only
 * to someone with authority over the location's container (rule 21).
 */
public record UpdateLocationRequest(
        @NotBlank @Size(max = 200) String name,
        @Valid Address address,
        @Size(max = 50) String phone,
        @Email @Size(max = 200) String email,
        UUID parentLocationId,
        @NotNull UUID locationTypeId,
        UUID operatedByOrgUnitId,
        @NotNull Set<LocationCapability> capabilities) {
}
