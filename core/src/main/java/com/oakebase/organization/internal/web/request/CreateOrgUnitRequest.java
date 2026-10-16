package com.oakebase.organization.internal.web.request;

import com.oakebase.shared.Code;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/** @param kind a free label - REGION, AREA, DEPARTMENT, TEAM… - that no rule reads */
public record CreateOrgUnitRequest(
        @NotNull UUID organizationId,
        @NotNull Code code,
        @NotBlank @Size(max = 30) String kind,
        @NotBlank @Size(max = 200) String name,
        UUID parentOrgUnitId) {
}
