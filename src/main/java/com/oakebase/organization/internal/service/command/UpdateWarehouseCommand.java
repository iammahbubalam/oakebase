package com.oakebase.organization.internal.service.command;

import com.oakebase.organization.api.type.WarehouseType;

/** Code and owning branch are absent — a warehouse never moves between branches. */
public record UpdateWarehouseCommand(
        String name,
        WarehouseType type,
        boolean allowNegativeStock) {
}
