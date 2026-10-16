package com.oakebase.organization.internal.service.command;

import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

public record CreateOrgUnitCommand(
        UUID organizationId,
        Code code,
        String kind,
        String name,
        @Nullable UUID parentOrgUnitId) {
}
