package com.oakebase.catalog.internal.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/** Code is absent: immutable once set, per {@code LifecycleEntity}. */
public record UpdateUomRequest(
        @NotNull UUID organizationId,
        @NotBlank @Size(max = 50) String name) {
}
