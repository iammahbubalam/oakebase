package com.oakebase.platform.api.settings;

import com.oakebase.platform.api.security.ScopeRef;

/**
 * Reads a setting's effective value (core plan 42). The read API every module uses.
 *
 * <p>Every value belongs to one organization: two organizations never share or see each other's settings, and the
 * organization is implied by the scope asked about (a location belongs to exactly one). <strong>Most specific
 * wins:</strong> a value set at the scope itself, else at the nearest place, org unit or organization above it (the
 * containment the permission grants use, {@code ScopeHierarchy}), else the declared default. A value is read when an
 * operation happens and never rewrites history.
 *
 * <p>No authorization check - a module-to-module contract like {@code LedgerQuery}; the module has already authorized
 * the operation that needs the value. Never fails for a well-declared setting: an unknown scope, or a stored value
 * the current definition no longer accepts, falls back to the default.
 */
public interface Settings {

    <T> T get(SettingDefinition<T> definition, ScopeRef scope);
}
