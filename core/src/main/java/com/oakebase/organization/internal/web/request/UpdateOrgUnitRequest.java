package com.oakebase.organization.internal.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/** A full replacement. Code and organization are absent. Moving it (a new parent) needs authority at both containers. */
public record UpdateOrgUnitRequest(
        @NotBlank @Size(max = 30) String kind,
        @NotBlank @Size(max = 200) String name,
        UUID parentOrgUnitId) {
}
