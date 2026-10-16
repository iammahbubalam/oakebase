package com.oakebase.organization.internal.web.request;

import com.oakebase.organization.api.type.LocationCapability;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;

/** Changing a type's defaults never changes locations that already exist. */
public record UpdateLocationTypeRequest(
        @NotBlank @Size(max = 100) String name,
        @NotNull Set<LocationCapability> capabilities) {
}
