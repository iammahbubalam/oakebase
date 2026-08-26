package com.oakebase.organization.internal.service;

import com.oakebase.organization.api.WarehouseType;

/** Code and owning branch are absent — a warehouse never moves between branches. */
public record UpdateWarehouseCommand(
        String name,
        WarehouseType type,
        boolean allowNegativeStock) {
}
