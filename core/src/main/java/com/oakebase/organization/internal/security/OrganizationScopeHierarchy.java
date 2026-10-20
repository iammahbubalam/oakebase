package com.oakebase.organization.internal.security;

import com.oakebase.organization.internal.persistence.LocationRepository;
import com.oakebase.organization.internal.persistence.OrgUnitRepository;
import com.oakebase.organization.internal.persistence.OrganizationRepository;
import com.oakebase.platform.api.security.ScopeHierarchy;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.security.ScopeType;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Answers "what contains this?" for the structural scopes, so a grant at a wider scope can cover a
 * narrower target.
 *
 * <p>Lives here rather than in {@code identity} because only this module knows the shape of the
 * organization trees, and {@code identity} may not import it - that dependency would be a cycle, and the
 * boundary test fails the build on cycles. {@code identity} asks through {@link ScopeHierarchy} and never
 * learns what a location is.
 *
 * <pre>
 *   organization
 *     ├── org unit      ancestors: the org units above it, then the organization
 *     └── location      ancestors: the locations above it, its EFFECTIVE org unit and that unit's
 *                       ancestors, then the organization
 * </pre>
 *
 * <p>A location's effective org unit is its own, else the nearest ancestor location's. So a grant at an
 * org unit reaches every location it effectively operates, and a grant at a location reaches the
 * locations beneath it. {@code LocationReachQuery} answers the same question for a whole list and
 * {@code ReachEqualsHasIT} proves the two agree.
 *
 * <p>Every recursive read is depth-capped and walks from one starting point; the database refuses loops.
 * An unknown, deleted or foreign-typed scope resolves to <strong>no ancestors</strong>, so only an exact
 * grant can match it - every unhappy path narrows access and none widens it.
 *
 * <p>Adding a scope type does not change this class. The module that owns the new concept - a partner
 * portal, the storefront - contributes its own implementation, and Spring dispatches on {@link #handles()}.
 */
@Component
class OrganizationScopeHierarchy implements ScopeHierarchy {

    private static final Set<ScopeType> HANDLED =
            Set.of(ScopeType.ORGANIZATION, ScopeType.ORG_UNIT, ScopeType.LOCATION);

    private final LocationRepository locations;
    private final OrgUnitRepository orgUnits;
    private final OrganizationRepository organizations;

    OrganizationScopeHierarchy(LocationRepository locations, OrgUnitRepository orgUnits,
                               OrganizationRepository organizations) {
        this.locations = locations;
        this.orgUnits = orgUnits;
        this.organizations = organizations;
    }

    @Override
    public boolean exists(ScopeRef scope) {
        if (scope == null) {
            return false;
        }
        return switch (scope.type()) {
            case ORGANIZATION -> organizations.existsById(scope.id());
            case ORG_UNIT -> orgUnits.existsById(scope.id());
            case LOCATION -> locations.existsById(scope.id());
        };
    }

    @Override
    public Set<ScopeType> handles() {
        return HANDLED;
    }

    /**
     * {@inheritDoc}
     *
     * <p><strong>Not {@code @Transactional}.</strong> This runs on the authorization path, before
     * the operation it is authorising has decided to do anything, and it makes a bounded number of
     * repository calls (one for a location) - each of which Spring Data already wraps in its own read-only transaction. Opening
     * one here would also put a transaction boundary outside {@code internal.service}, which the
     * boundary test forbids for good reason: the transaction is the application service's to own.
     *
     * <p>An unknown, deleted or foreign-typed scope resolves to <strong>no ancestors</strong>, so
     * only an exact grant can match it. Every unhappy path narrows access; none widens it.
     */
    @Override
    public List<ScopeRef> ancestorsOf(ScopeRef scope) {
        if (scope == null) {
            return List.of();
        }
        return switch (scope.type()) {
            // Already the outermost scope. Nothing contains an organization.
            case ORGANIZATION -> List.of();
            case LOCATION -> locations.containersOf(scope.id()).stream()
                    .map(row -> new ScopeRef(ScopeType.valueOf(row.getType()), row.getId()))
                    .toList();
            case ORG_UNIT -> orgUnitAncestors(scope.id());
        };
    }

    /** The org units above this one, nearest first, then its organization. Unknown resolves to none. */
    private List<ScopeRef> orgUnitAncestors(UUID orgUnitId) {
        Optional<UUID> organizationId = orgUnits.findOrganizationIdById(orgUnitId);
        if (organizationId.isEmpty()) {
            return List.of();
        }
        List<ScopeRef> ancestors = new ArrayList<>();
        orgUnits.ancestorsOf(orgUnitId).forEach(id -> ancestors.add(ScopeRef.orgUnit(id)));
        ancestors.add(ScopeRef.organization(organizationId.get()));
        return ancestors;
    }

}
