package com.oakebase.inventory.internal.service;

import com.oakebase.inventory.internal.permission.InventoryPermission;
import com.oakebase.organization.api.query.LocationQuery;
import com.oakebase.organization.api.query.LocationReachQuery;
import com.oakebase.organization.api.view.LocationReach;
import com.oakebase.organization.api.view.LocationView;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.ScopeRef;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Which locations a person may know about, by the inventory permissions they hold there - the one place
 * that answers it, so a transfer, the picker and the availability read cannot disagree.
 *
 * <p>Holding any of {@code READ}, the three transfer permissions, {@code COUNT} and {@code ADJUST} at a location means you may know it
 * exists and what is in the transfers that touch it. A grant at an org unit or a location covers everything
 * beneath it (core plan 25), so a regional manager sees every store in the region without being granted
 * each one. Separately, a person who may <em>request</em> stock anywhere in the organization may see every
 * location stock could be requested from: choosing where to ask is the job, and a store manager holds no
 * grant at the locations they ask.
 */
@Component
class InventoryLocations {

    /** Holding any of these at a location is enough to know it exists. */
    private static final List<InventoryPermission> SEE = List.of(InventoryPermission.READ,
            InventoryPermission.TRANSFER_REQUEST, InventoryPermission.TRANSFER_DISPATCH,
            InventoryPermission.TRANSFER_RECEIVE, InventoryPermission.COUNT, InventoryPermission.ADJUST);

    private final AuthorizationService authorization;
    private final LocationQuery locations;
    private final LocationReachQuery reach;

    InventoryLocations(AuthorizationService authorization, LocationQuery locations, LocationReachQuery reach) {
        this.authorization = authorization;
        this.locations = locations;
        this.reach = reach;
    }

    boolean canSee(LocationView location) {
        return SEE.stream().anyMatch(permission -> authorization.has(permission, ScopeRef.location(location.id())));
    }

    /**
     * The locations whose transfers and stock the caller may see, or {@code null} for all of them (an
     * organization-wide holder or a super admin). One reach query, however many locations there are.
     */
    @Nullable Set<UUID> visibleLocations(UUID organizationId) {
        LocationReach seen = reachOf(organizationId, SEE);
        return seen.all() ? null : seen.ids();
    }

    /** Whether the caller may request stock at <em>some</em> location of the organization (or all of it). */
    boolean mayRequestAnywhere(UUID organizationId) {
        return !reachOf(organizationId, List.of(InventoryPermission.TRANSFER_REQUEST)).isEmpty();
    }

    private LocationReach reachOf(UUID organizationId, List<InventoryPermission> anyOf) {
        CurrentUser caller = authorization.current();
        if (caller.superAdmin()) {
            return LocationReach.EVERYTHING;
        }
        return reach.within(organizationId, caller.scopesHolding(anyOf));
    }

    /** What a permission about this location is checked against. */
    static ScopeRef scopeOf(LocationView location) {
        return ScopeRef.location(location.id());
    }
}
