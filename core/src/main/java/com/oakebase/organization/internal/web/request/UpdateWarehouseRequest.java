package com.oakebase.organization.internal.web.request;

import com.oakebase.organization.api.type.WarehouseType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Code and organization are absent: neither can change once a warehouse is created. */
public record UpdateWarehouseRequest(
        @NotBlank @Size(max = 200) String name,
        WarehouseType type,
        Boolean allowNegativeStock) {

    public WarehouseType typeOrDefault() {
        return type == null ? WarehouseType.MAIN : type;
    }

    public boolean allowNegativeOrDefault() {
        return Boolean.TRUE.equals(allowNegativeStock);
    }
}
