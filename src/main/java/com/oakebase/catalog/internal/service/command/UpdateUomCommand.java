package com.oakebase.catalog.internal.service.command;

import java.util.UUID;

/** @param callerOrganizationId see {@link CreateUomCommand}. */
public record UpdateUomCommand(UUID callerOrganizationId, String name) {
}
