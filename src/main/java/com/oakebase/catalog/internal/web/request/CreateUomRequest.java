package com.oakebase.catalog.internal.web.request;

import com.oakebase.shared.Code;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * @param organizationId not stored — checked against {@code UOM_MANAGE} at the caller's own
 *                        organization. See {@code CreateUomCommand}.
 */
public record CreateUomRequest(
        @NotNull UUID organizationId,
        @NotNull Code code,
        @NotBlank @Size(max = 50) String name) {
}
