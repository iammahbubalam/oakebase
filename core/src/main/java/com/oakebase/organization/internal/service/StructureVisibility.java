package com.oakebase.organization.internal.service;

import com.oakebase.organization.api.view.LocationReach;
import com.oakebase.organization.internal.persistence.LocationRepository;
import com.oakebase.organization.internal.persistence.OrgUnitRepository;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.Permission;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.security.ScopeType;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Which locations and org units a caller may <em>see</em> (core plan 29, shared thread F-012) - one rule, in one
 * place, so a list and a by-id read cannot disagree.
 *
 * <blockquote>You can see the places you can act in. A place is visible to anyone whose grants reach it - at it,
 * above it, or through the org unit that runs it - whatever the permission is; and the org units on the chain
 * above a visible place are visible too. An organization-wide grant of something unrelated reveals nothing:
 * the structure then needs {@code LOCATION_READ} / {@code ORG_UNIT_READ}, as before.</blockquote>
 *
 * <p>Visibility is read-only. It exposes what {@code LocationView} / {@code OrgUnitView} already carry; every
 * write rule (permission and scope, rule 12; container authority, rule 21) is decided elsewhere and unchanged.
 * A place outside every grant is still the same 404 as an unknown id (rule 16).
 *
 * <p>Depends on repositories only, so both services can use it without a cycle. Every method answers for a
 * whole list in a number of queries that does not grow with the number of places - one reach query, one
 * subtree query per org-unit grant the caller holds, one for the effective units of the reached locations and
 * one for their ancestors.
 */
@Component
class StructureVisibility {

    /** An {@code IN ()} with nothing in it is invalid SQL; a list that matches nothing is this instead. */
    private static final UUID NOTHING = new UUID(0L, 0L);

    private final LocationRepository locations;
    private final OrgUnitRepository orgUnits;

    StructureVisibility(LocationRepository locations, OrgUnitRepository orgUnits) {
        this.locations = locations;
        this.orgUnits = orgUnits;
    }

    // ---------------------------------------------------------------- locations

    /**
     * The locations of {@code organizationId} that grants at these scopes reach: an organization scope of this
     * organization reaches all of them, an org unit every location it (or a unit beneath it) runs, a location
     * itself and the ones inside it. Scopes of another organization reach nothing. This is the definition
     * {@code LocationReachQuery} publishes; it lives here so the visibility rule reuses it exactly.
     */
    LocationReach reachOf(UUID organizationId, Collection<ScopeRef> scopes) {
        Set<UUID> orgUnitIds = new HashSet<>();
        Set<UUID> locationIds = new HashSet<>();
        for (ScopeRef scope : scopes) {
            switch (scope.type()) {
                case ORGANIZATION -> {
                    if (scope.id().equals(organizationId)) {
                        return LocationReach.EVERYTHING;
                    }
                }
                case ORG_UNIT -> orgUnitIds.add(scope.id());
                case LOCATION -> locationIds.add(scope.id());
                default -> {
                    // No other scope type reaches a location.
                }
            }
        }
        if (orgUnitIds.isEmpty() && locationIds.isEmpty()) {
            return LocationReach.of(Set.of());
        }
        return LocationReach.of(new HashSet<>(locations.reachableBy(organizationId,
                orgUnitIds.isEmpty() ? Set.of(NOTHING) : orgUnitIds,
                locationIds.isEmpty() ? Set.of(NOTHING) : locationIds)));
    }

    /**
     * The locations the caller may see: what {@code read} grants reach (as before - an organization-wide reader
     * sees all), plus every location the caller acts in through a grant of <em>any</em> permission at a
     * location or an org unit.
     */
    LocationReach visibleLocations(UUID organizationId, CurrentUser caller, Permission read) {
        if (caller.superAdmin()) {
            return LocationReach.EVERYTHING;
        }
        LocationReach reading = reachOf(organizationId, caller.scopesHolding(List.of(read)));
        if (reading.all()) {
            return reading;
        }
        Set<ScopeRef> placeScopes = placeScopes(caller);
        // Every grant is also "a grant of any permission", so when the read grants already are all the grants below
        // the organization, acting adds nothing and the second reach query would only repeat the first.
        if (placeScopes.equals(caller.scopesHolding(List.of(read)).stream()
                .filter(scope -> !scope.isOfType(ScopeType.ORGANIZATION)).collect(Collectors.toSet()))) {
            return reading;
        }
        LocationReach acting = reachOf(organizationId, placeScopes);
        if (acting.isEmpty()) {
            return reading;
        }
        Set<UUID> ids = new HashSet<>(reading.ids());
        ids.addAll(acting.ids());
        return LocationReach.of(ids);
    }

    /** The locations the caller acts in - the part of {@link #visibleLocations} that needs no read permission. */
    LocationReach actingLocations(UUID organizationId, CurrentUser caller) {
        return caller.superAdmin() ? LocationReach.EVERYTHING : reachOf(organizationId, placeScopes(caller));
    }

    // ---------------------------------------------------------------- org units

    /**
     * The org units of {@code organizationId} the caller may see, or {@code null} for all of them: those at or
     * beneath an org unit where the caller holds <em>any</em> permission (this includes {@code read}, so an
     * {@code ORG_UNIT_READ} grant at a unit is just one more grant there), the units above it, and the units that
     * run the locations the caller acts in, with the units above those - the chain {@code can()} walks. An
     * organization-wide {@code read} sees them all.
     *
     * <p>Ids of other organizations can appear in the intermediate sets (a grant is a scope of one organization
     * and the recursive reads do not filter by it - a unit tree never spans organizations, V2's
     * {@code org_unit_parent_same_org}), so the caller intersects the result with the organization's own units.
     */
    @Nullable Set<UUID> visibleOrgUnits(UUID organizationId, CurrentUser caller, Permission read) {
        if (caller.superAdmin()) {
            return null;
        }
        if (caller.scopesHolding(List.of(read)).contains(ScopeRef.organization(organizationId))) {
            return null;
        }
        Set<ScopeRef> placeScopes = placeScopes(caller);
        Set<UUID> visible = new HashSet<>();
        Set<UUID> chainStarts = new HashSet<>();
        for (ScopeRef scope : placeScopes) {
            if (scope.isOfType(ScopeType.ORG_UNIT)) {
                orgUnits.subtreeOf(scope.id()).forEach(row -> visible.add(row.getId()));
                chainStarts.add(scope.id());
            }
        }
        // Also the units that run every place reached below a location or org-unit grant: a place cannot be named
        // without the unit it reports (LocationView.operatedByOrgUnitId), and that unit's chain completes can().
        LocationReach acting = reachOf(organizationId, placeScopes);
        if (!acting.isEmpty() && !acting.all()) {
            locations.effectiveOrgUnits(acting.ids())
                    .forEach(row -> chainStarts.add(row.getOrgUnitId()));
        }
        if (!chainStarts.isEmpty()) {
            visible.addAll(orgUnits.chainOfAny(chainStarts));
        }
        return visible;
    }

    // ---------------------------------------------------------------- helpers

    /** Where the caller acts, below the organization: the scopes that make a place visible. */
    private static Set<ScopeRef> placeScopes(CurrentUser caller) {
        return caller.scopesOfAnyGrant().stream()
                .filter(scope -> !scope.isOfType(ScopeType.ORGANIZATION))
                .collect(Collectors.toUnmodifiableSet());
    }
}
