package com.oakebase.organization.internal.web.request;

import com.oakebase.organization.api.type.WarehouseType;
import com.oakebase.shared.Code;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record CreateWarehouseRequest(
        @NotNull UUID organizationId,
        @NotNull Code code,
        @NotBlank @Size(max = 200) String name,
        WarehouseType type,
        Boolean allowNegativeStock) {

    public WarehouseType typeOrDefault() {
        return type == null ? WarehouseType.MAIN : type;
    }

    /** Absent means deny. Negative stock is opt-in, never a default. */
    public boolean allowNegativeOrDefault() {
        return Boolean.TRUE.equals(allowNegativeStock);
    }
}
