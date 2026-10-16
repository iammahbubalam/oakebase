package com.oakebase.organization.internal.service.command;

import com.oakebase.organization.api.type.LocationCapability;

import java.util.Set;

public record UpdateLocationTypeCommand(String name, Set<LocationCapability> capabilities) {
}
