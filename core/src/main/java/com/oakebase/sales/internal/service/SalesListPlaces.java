package com.oakebase.sales.internal.service;

import com.oakebase.organization.api.query.LocationReachQuery;
import com.oakebase.organization.api.query.OrgUnitQuery;
import com.oakebase.organization.api.view.LocationReach;
import com.oakebase.platform.api.jdbc.DocumentKeyset;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.sales.internal.permission.SalesPermission;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Which places a sales list covers (core plan 25). A caller reads the documents of every location their
 * {@code SALES.READ} grants reach - a grant at the organization reaches all, at an org unit every location
 * that unit runs, at a location that location and the ones inside it - so a regional manager lists their whole
 * region in one call, without naming a location. One reach query for the page, not one check per row.
 *
 * <p>{@code locationId} narrows to one place and {@code orgUnitId} to the documents stamped with that unit or
 * any unit beneath it; both can only narrow, never widen. Asking for a place outside the reach is an empty
 * page, indistinguishable from "none yet" (rule 16).
 */
@Component
class SalesListPlaces {

    private final AuthorizationService authorization;
    private final LocationReachQuery reach;
    private final OrgUnitQuery orgUnits;

    SalesListPlaces(AuthorizationService authorization, LocationReachQuery reach, OrgUnitQuery orgUnits) {
        this.authorization = authorization;
        this.reach = reach;
        this.orgUnits = orgUnits;
    }

    /**
     * The locations a read of {@code organizationId} covers: every location the caller's {@code SALES.READ} grants reach,
     * narrowed to {@code locationId} and/or to the locations {@code orgUnitId} (or a unit beneath it) runs <em>now</em>.
     * Narrowing only ever removes; a place outside the reach is simply absent, never an error (rule 16). Used by reads that
     * answer "for these places" rather than "these documents" (core plan 30), where the stamp on a document is not the point.
     */
    LocationReach readableLocations(UUID organizationId, @Nullable UUID locationId, @Nullable UUID orgUnitId) {
        CurrentUser caller = authorization.current();
        LocationReach seen = caller.superAdmin() ? LocationReach.EVERYTHING
                : reach.within(organizationId, caller.scopesHolding(List.of(SalesPermission.READ)));
        if (orgUnitId != null && !seen.isEmpty()) {
            seen = intersect(seen, reach.within(organizationId, List.of(ScopeRef.orgUnit(orgUnitId))));
        }
        if (locationId != null) {
            seen = seen.contains(locationId) ? LocationReach.of(Set.of(locationId)) : LocationReach.of(Set.of());
        }
        return seen;
    }

    private static LocationReach intersect(LocationReach a, LocationReach b) {
        if (a.all()) {
            return b;
        }
        if (b.all()) {
            return a;
        }
        Set<UUID> both = new HashSet<>(a.ids());
        both.retainAll(b.ids());
        return LocationReach.of(both);
    }

    /** The place conditions for a list, or empty when nothing can match. */
    Optional<List<DocumentKeyset.Condition>> conditions(UUID organizationId, @Nullable UUID locationId,
                                                        @Nullable UUID orgUnitId) {
        CurrentUser caller = authorization.current();
        LocationReach seen = caller.superAdmin() ? LocationReach.EVERYTHING
                : reach.within(organizationId, caller.scopesHolding(List.of(SalesPermission.READ)));
        return DocumentKeyset.places(seen.all() ? null : seen.ids(), locationId,
                orgUnitId == null ? null : orgUnits.subtreeIds(orgUnitId));
    }
}
