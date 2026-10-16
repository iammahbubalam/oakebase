package com.oakebase.organization.internal.service.command;

import com.oakebase.organization.api.type.LocationCapability;
import com.oakebase.shared.Code;

import java.util.Set;
import java.util.UUID;

public record CreateLocationTypeCommand(
        UUID organizationId,
        Code code,
        String name,
        Set<LocationCapability> capabilities) {
}
