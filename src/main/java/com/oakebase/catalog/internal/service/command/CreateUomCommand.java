package com.oakebase.catalog.internal.service.command;

import com.oakebase.shared.Code;

import java.util.UUID;

/**
 * @param callerOrganizationId not stored — {@code uom} is global. Present only so
 *                              {@code UOM_MANAGE} can be checked at the caller's own organization,
 *                              per plan 05's "Permissions" section.
 */
public record CreateUomCommand(UUID callerOrganizationId, Code code, String name) {
}
