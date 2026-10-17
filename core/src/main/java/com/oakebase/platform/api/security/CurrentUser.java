package com.oakebase.platform.api.security;

import java.util.Collection;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The authenticated caller, resolved once per request: who they are and everything they may do.
 *
 * <p>Resolved once and held in the security context, so an authorization check is a set comparison
 * rather than a query. That is what makes it affordable to check on every service method instead
 * of only at the edge.
 *
 * <p>Immutable and free of infrastructure: no entity, no session, no {@code HttpServletRequest}.
 * Any realm can produce one, and {@link #holds} is testable with no Spring and no database.
 */
public record CurrentUser(
        UUID id,
        PrincipalType type,
        String displayName,
        boolean superAdmin,
        Set<Grant> grants) {

    public CurrentUser {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        // Required, but a realm with no real name passes the login identifier — a phone number for
        // a customer, a username for staff. Something must render in a session list either way.
        if (displayName == null || displayName.isBlank()) {
            throw new IllegalArgumentException("displayName must not be blank");
        }
        // Set.copyOf: defensive, immutable, and it rejects a null grant at construction rather
        // than letting one reach the matching logic.
        grants = grants == null ? Set.of() : Set.copyOf(grants);
    }

    /**
     * Whether this caller may exercise the permission within any of the acceptable scopes.
     *
     * <p>The caller supplies the target scope <em>and</em> its ancestors, already resolved by
     * {@link ScopeHierarchy}. Keeping the resolution outside is what lets this stay a pure
     * function — no repository, no service, no reason it cannot be exhaustively unit tested.
     *
     * <p>A super administrator is deliberately <strong>not</strong> short-circuited here. That
     * decision belongs to the authorization service, which is also where it gets audited; a value
     * object silently answering "yes to everything" would be a bypass hidden in a record.
     *
     * <p>The target and its ancestors are <strong>separate parameters</strong> on purpose. A single
     * "acceptable scopes" collection reads fine and invites a caller to pass only
     * {@code hierarchy.ancestorsOf(target)} — forgetting the target itself, and silently denying
     * every exact grant. Splitting them makes that mistake impossible to write: the target is
     * required and cannot be omitted.
     *
     * <p>Ancestors are a {@link Set} because this is a membership test — order is meaningless,
     * duplicates are noise, and the lookup stays constant-time per grant.
     *
     * @param target    the exact thing being acted on
     * @param ancestors the scopes containing it, from {@link ScopeHierarchy}; empty is normal and
     *                  means only an exact grant can match
     */
    public boolean holds(Permission permission, ScopeRef target, Set<ScopeRef> ancestors) {
        Objects.requireNonNull(permission, "permission");
        Objects.requireNonNull(target, "target scope");

        return grants.stream()
                .filter(grant -> grant.isFor(permission))
                .anyMatch(grant -> grant.scope().equals(target)
                        || (ancestors != null && ancestors.contains(grant.scope())));
    }

    /**
     * The scopes at which this caller holds <em>any</em> of the permissions — the input a list needs to
     * ask {@code LocationReachQuery} "which locations can this caller see?" in one query instead of one
     * authorization check per row.
     *
     * <p>Pure, like {@link #holds}: no repository, so the super-admin bypass is deliberately not applied
     * here — the caller handles {@link #superAdmin()} before asking.
     */
    public Set<ScopeRef> scopesHolding(Collection<? extends Permission> anyOf) {
        Objects.requireNonNull(anyOf, "permissions");
        return grants.stream()
                .filter(grant -> anyOf.stream().anyMatch(grant::isFor))
                .map(Grant::scope)
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * The scopes at which this caller holds <em>any</em> permission at all - "where does this person act?".
     * What a place's visibility is built on (core plan 29): you can see the places you can act in, whatever
     * the permission is. Pure, like {@link #scopesHolding}; the super-admin bypass is the caller's to apply.
     */
    public Set<ScopeRef> scopesOfAnyGrant() {
        return grants.stream()
                .map(Grant::scope)
                .collect(Collectors.toUnmodifiableSet());
    }

    /** Every distinct permission code held, in any scope. Used by {@code /me} to drive the UI. */
    public Set<String> permissionCodes() {
        // An explicit lambda rather than Grant::permissionCode. The method reference makes the
        // receiver the function's parameter, and the compiler's null analysis cannot prove a
        // Function<Grant, String> parameter is non-null, so it warns on every such reference.
        // The lambda states it locally and reads the same.
        return grants.stream()
                .map(grant -> grant.permissionCode())
                .collect(Collectors.toUnmodifiableSet());
    }

    /** Never logs the grant set: it is large, and it belongs in an audit entry rather than a log line. */
    @Override
    public String toString() {
        return type + ":" + id + (superAdmin ? " (super admin)" : "") + " grants=" + grants.size();
    }
}
