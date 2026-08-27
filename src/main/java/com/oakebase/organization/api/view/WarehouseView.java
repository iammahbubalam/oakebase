package com.oakebase.organization.api.view;

import com.oakebase.organization.api.type.WarehouseType;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;

import java.util.UUID;

public record WarehouseView(
        UUID id,
        UUID organizationId,
        Code code,
        String name,
        WarehouseType type,
        boolean allowNegativeStock,
        LifecycleStatus status,
        long version) {
}
