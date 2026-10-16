package com.oakebase.organization.internal.web.request;

import com.oakebase.organization.api.type.LocationCapability;
import com.oakebase.shared.Code;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;
import java.util.UUID;

/** @param capabilities what a new location of this type starts with; empty is valid (an office) */
public record CreateLocationTypeRequest(
        @NotNull UUID organizationId,
        @NotNull Code code,
        @NotBlank @Size(max = 100) String name,
        @NotNull Set<LocationCapability> capabilities) {
}
