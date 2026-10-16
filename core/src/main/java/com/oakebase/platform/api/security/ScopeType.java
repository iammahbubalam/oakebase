package com.oakebase.platform.api.security;

/**
 * The kind of thing a grant is limited to.
 *
 * <p>A permission says <em>what</em>; a scope says <em>where</em>. Both are always required —
 * "may adjust stock" without "in which location" is a cross-location data leak waiting for someone
 * to guess an id.
 *
 * <p>Adding a value is the entire cost of a new dimension of access: a supplier portal adds
 * {@code PARTNER}, the storefront adds {@code CUSTOMER}, delivery zones add {@code DELIVERY_ZONE}.
 * Each needs one {@link ScopeHierarchy} implementation in the module that owns it, and no change
 * to the authorization engine.
 *
 * <p>Persisted as {@code varchar} with a {@code CHECK}, never an ordinal — reordering this enum
 * must not silently re-point every stored grant.
 */
public enum ScopeType {

    /** A legal entity. The outermost scope: covers every org unit and location beneath it. */
    ORGANIZATION,

    /**
     * A unit of responsibility - a region, an area, a department (core plan 25). Covers itself, every
     * org unit beneath it, and every location those units operate.
     */
    ORG_UNIT,

    /**
     * A physical location - a store, a distribution centre, a factory line (core plan 25). Covers itself
     * and every location beneath it.
     */
    LOCATION
}
