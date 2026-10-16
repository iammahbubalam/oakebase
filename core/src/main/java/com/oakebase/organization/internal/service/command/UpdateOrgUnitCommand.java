package com.oakebase.organization.internal.service.command;

import org.jspecify.annotations.Nullable;

import java.util.UUID;

/** A full replacement, like {@link UpdateLocationCommand}: a changed parent needs authority at both containers. */
public record UpdateOrgUnitCommand(String kind, String name, @Nullable UUID parentOrgUnitId) {
}
