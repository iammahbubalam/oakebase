package com.oakebase.organization.internal.service;

import com.oakebase.organization.api.WarehouseType;
import com.oakebase.shared.Code;

import java.util.UUID;

public record CreateWarehouseCommand(
        UUID branchId,
        Code code,
        String name,
        WarehouseType type,
        boolean allowNegativeStock) {
}
