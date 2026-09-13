package com.oakebase.platform.api.security;

/**
 * The kind of thing a grant is limited to.
 *
 * <p>A permission says <em>what</em>; a scope says <em>where</em>. Both are always required —
 * "may adjust stock" without "in which warehouse" is a cross-branch data leak waiting for someone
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

    /** A legal entity. The outermost scope: covers every branch and warehouse beneath it. */
    ORGANIZATION,

    /** An operational unit. Covers itself only — a branch does not contain warehouses. */
    BRANCH,

    /** A stock location. Covers itself only. */
    WAREHOUSE
}
