package com.oakebase.platform.api.settings;

/**
 * Where the permission to change a setting is checked (core plan 42).
 *
 * <p>{@link #AT_SCOPE} for ordinary preferences: whoever manages a place may set its own value. {@link #AT_CONTAINER}
 * for anything that loosens a control: a store manager must not be able to give their own store a weaker rule, so the
 * permission is checked at the place that contains it - the principle of rule 21 for structure, which
 * {@code LocationSettingService} already applies to negative stock. At organization level the two are the same.
 */
public enum ChangeAuthority {
    AT_SCOPE,
    AT_CONTAINER
}
