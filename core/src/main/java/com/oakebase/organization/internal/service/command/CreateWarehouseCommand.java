package com.oakebase.organization.internal.service.command;

import com.oakebase.organization.api.type.WarehouseType;
import com.oakebase.shared.Code;

import java.util.UUID;

public record CreateWarehouseCommand(
        UUID organizationId,
        Code code,
        String name,
        WarehouseType type,
        boolean allowNegativeStock) {
}
