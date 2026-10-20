package com.oakebase.platform.api.security;

import java.util.List;
import java.util.Set;

/**
 * Explains how one kind of scope nests inside another, so a grant at a wider scope covers a
 * narrower target.
 *
 * <p>A user granted a role at {@code ORGANIZATION:acme} can act on a location of Acme. Deciding
 * that needs the location's ancestry, which only the module owning locations knows — and
 * {@code identity} may not import it. So the module that owns a scope implements this, and
 * {@code identity} asks.
 *
 * <p>Implementations are collected by Spring and dispatched on {@link #handles()}. A new scope
 * type is one enum constant plus one implementation, in the module that owns the concept:
 * {@code partner} for {@code PARTNER}, {@code ecom} for {@code CUSTOMER}. The authorization engine
 * does not change.
 *
 * <p><strong>Deny by default:</strong> a scope type no implementation handles resolves to no
 * ancestors, so only an exact grant can match. Absence of information never widens access.
 */
public interface ScopeHierarchy {

    /** The scope types this implementation can resolve. Must not be empty. */
    Set<ScopeType> handles();

    /**
     * Whether this scope exists - a settings or grant row must never point at an id nobody owns. Asked on the
     * configuration paths (core plan 42: settings are written and listed against a place); the authorization hot path
     * never calls it.
     */
    boolean exists(ScopeRef scope);

    /**
     * The scopes that contain the given one, widest last, <strong>excluding the scope itself</strong>
     * — a grant on the exact scope is matched separately and needs no hierarchy to find.
     *
     * <p>For a location: the locations above it, its effective org unit and that unit's ancestors, then
     * {@code ORGANIZATION:owner}. A grant on a location never covers its parent or a sibling.
     *
     * @return an empty list when the scope has no parents, is unknown, or has been deleted —
     *         all three mean the same thing to a caller, and all three deny
     */
    List<ScopeRef> ancestorsOf(ScopeRef scope);
}
