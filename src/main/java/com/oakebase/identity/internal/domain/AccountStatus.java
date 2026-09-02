package com.oakebase.identity.internal.domain;

/**
 * What an account may currently do.
 *
 * <p>Deliberately not {@code shared.LifecycleStatus}: master data is active or archived, but an
 * account has a third state that is neither — locked by failed attempts, temporary, and reversed
 * by time rather than by an administrator.
 *
 * <p>Only {@link #ACTIVE} authenticates. Everything else denies, and because grants are resolved
 * from the database on every request, a change here takes effect on the caller's next request
 * rather than whenever their token happens to expire.
 */
public enum AccountStatus {

    /** Normal. The only state that may sign in. */
    ACTIVE,

    /** Turned off by an administrator — someone who left. Reversed only by an administrator. */
    DISABLED,

    /** Too many failed attempts. Reversed by time, or by an administrator who believes the user. */
    LOCKED;

    public boolean canAuthenticate() {
        return this == ACTIVE;
    }
}
