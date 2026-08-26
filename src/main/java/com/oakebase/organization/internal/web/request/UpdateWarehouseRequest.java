package com.oakebase.organization.internal.web.request;

import com.oakebase.organization.api.type.WarehouseType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Code and owning branch are absent: a warehouse never moves between branches. */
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
