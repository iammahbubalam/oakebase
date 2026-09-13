package com.oakebase.organization.internal.service.command;

import com.oakebase.organization.api.type.WarehouseType;

/** Code and owning organization are absent — a warehouse never changes company. */
public record UpdateWarehouseCommand(
        String name,
        WarehouseType type,
        boolean allowNegativeStock) {
}
