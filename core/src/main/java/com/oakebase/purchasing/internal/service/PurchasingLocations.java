package com.oakebase.purchasing.internal.service;

import com.oakebase.organization.api.query.LocationQuery;
import com.oakebase.organization.api.query.LocationReachQuery;
import com.oakebase.organization.api.query.OrgUnitQuery;
import com.oakebase.organization.api.type.LocationCapability;
import com.oakebase.organization.api.view.LocationReach;
import com.oakebase.organization.api.view.LocationView;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.jdbc.DocumentKeyset;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.purchasing.internal.permission.PurchasingPermission;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.oakebase.purchasing.internal.error.PurchasingError.LOCATION_CANNOT_RECEIVE;
import static com.oakebase.purchasing.internal.error.PurchasingError.LOCATION_INACTIVE;
import static com.oakebase.purchasing.internal.error.PurchasingError.LOCATION_NOT_FOUND;

/**
 * Where goods are received: a location, or a store that takes them straight in (core plans 23 and 25). One
 * place for the two questions every receiving document asks - may this caller see and act at that location
 * (a grant at the location, at an org unit that operates it, or at the organization covers it), and is it a
 * place goods may go to - so {@code GoodsReceiptService} and {@code DirectPurchaseService} cannot drift apart.
 */
@Component
class PurchasingLocations {

    private final LocationQuery locations;
    private final LocationReachQuery reach;
    private final OrgUnitQuery orgUnits;
    private final AuthorizationService authorization;
    private final AuditLog audit;

    PurchasingLocations(LocationQuery locations, LocationReachQuery reach, OrgUnitQuery orgUnits,
                        AuthorizationService authorization, AuditLog audit) {
        this.locations = locations;
        this.reach = reach;
        this.orgUnits = orgUnits;
        this.authorization = authorization;
        this.audit = audit;
    }

    /**
     * A caller with no visibility at all on this place cannot tell it from one that does not exist
     * (404, rule 16), even on a create-shaped call with no document to load first; one who can see it
     * but lacks {@code action} there gets an ordinary 403; only then is it checked to be an ordinary,
     * active location of {@code organizationId} (409) - so that answer never reveals a foreign location.
     */
    LocationView requireReceivable(UUID locationId, UUID organizationId, PurchasingPermission action) {
        LocationView point = requireReadable(locationId);
        authorization.require(action, ScopeRef.location(locationId));
        if (!usable(point) || !point.organizationId().equals(organizationId)) {
            throw DomainException.conflict(LOCATION_INACTIVE,
                    "location " + locationId + " is archived, is the in-transit location, or does not "
                            + "belong to organization " + organizationId,
                    Map.of("locationId", locationId.toString()));
        }
        // Rule 18: the location able, then the person allowed. Asked when goods arrive, not when an existing
        // receipt is reversed or read, so switching "receives" off never strands a document.
        if (!point.can(LocationCapability.RECEIVE)) {
            throw DomainException.conflict(LOCATION_CANNOT_RECEIVE,
                    point.name() + " (" + point.code() + ") is not set up to receive goods. Switch on \"receives "
                            + "goods\" for it in Locations, or receive at another location.",
                    Map.of("locationId", locationId.toString()));
        }
        // Goods arriving make the location "in use": hold it against a concurrent archive (core plan 25).
        if (!locations.holdActive(locationId)) {
            throw DomainException.conflict(LOCATION_INACTIVE, "location " + locationId + " was archived meanwhile",
                    Map.of("locationId", locationId.toString()));
        }
        return point;
    }

    /** Active and not the system transit location: the test every ordinary document applies. */
    private static boolean usable(LocationView location) {
        return location.status().isActive() && !location.isSystem();
    }

    /** {@code READ} at the location's own scope, else the audited 404 of an id that is not there. */
    LocationView requireReadable(UUID locationId) {
        LocationView point = locations.findById(locationId)
                .orElseThrow(() -> notFound(locationId));
        if (!authorization.has(PurchasingPermission.READ, ScopeRef.location(locationId))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", locationId,
                    Map.of("permission", PurchasingPermission.READ.code(),
                            "scopeType", "LOCATION",
                            "principal", authorization.current().id().toString()));
            throw notFound(locationId);
        }
        return point;
    }

    /** Whether the caller may read documents received at this location. */
    boolean canRead(UUID locationId) {
        return authorization.has(PurchasingPermission.READ, ScopeRef.location(locationId));
    }

    /**
     * Whether the caller holds {@code READ} at any location of the organization - what a purchase order
     * needs, since it names no receiving place and the storekeeper who receives against it must be able to
     * open it (core plan 19f.3). One reach query, not one check per location.
     */
    boolean canReadAnyIn(UUID organizationId) {
        CurrentUser caller = authorization.current();
        return caller.superAdmin()
                || !reach.within(organizationId, caller.scopesHolding(List.of(PurchasingPermission.READ))).isEmpty();
    }

    /**
     * The place conditions for a receiving-document list (core plan 25): every location the caller's
     * {@code PURCHASING.READ} grants reach, narrowed by the location and/or org unit asked for - so a regional
     * manager lists their whole region without naming a location. Empty when nothing can match (an empty page,
     * rule 16).
     */
    Optional<List<DocumentKeyset.Condition>> listConditions(UUID organizationId, @Nullable UUID locationId,
                                                            @Nullable UUID orgUnitId) {
        CurrentUser caller = authorization.current();
        LocationReach seen = caller.superAdmin() ? LocationReach.EVERYTHING
                : reach.within(organizationId, caller.scopesHolding(List.of(PurchasingPermission.READ)));
        return DocumentKeyset.places(seen.all() ? null : seen.ids(), locationId,
                orgUnitId == null ? null : orgUnits.subtreeIds(orgUnitId));
    }

    private static DomainException notFound(UUID locationId) {
        return DomainException.notFound(LOCATION_NOT_FOUND, "location", locationId);
    }
}
