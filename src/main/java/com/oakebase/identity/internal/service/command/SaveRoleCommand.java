package com.oakebase.identity.internal.service.command;

import java.util.Set;

/**
 * Create or edit a role.
 *
 * @param code           immutable once set, and ignored on edit. A role's code appears in
 *                       assignments and audit entries; changing it would rewrite history.
 * @param permissionCodes the complete set, not a delta. An edit replaces rather than merges, so
 *                        the request says what the role grants instead of what changed — which
 *                        means two concurrent edits cannot combine into a role neither asked for.
 */
public record SaveRoleCommand(String code, String name, String description,
                              Set<String> permissionCodes) {
}
