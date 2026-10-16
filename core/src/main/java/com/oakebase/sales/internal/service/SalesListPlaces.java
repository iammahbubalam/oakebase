package com.oakebase.sales.internal.service;

import com.oakebase.organization.api.query.LocationReachQuery;
import com.oakebase.organization.api.query.OrgUnitQuery;
import com.oakebase.organization.api.view.LocationReach;
import com.oakebase.platform.api.jdbc.DocumentKeyset;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.sales.internal.permission.SalesPermission;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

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
