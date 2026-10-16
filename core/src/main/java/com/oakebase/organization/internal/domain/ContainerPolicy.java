package com.oakebase.organization.internal.domain;

import com.oakebase.organization.api.view.LocationView;
import com.oakebase.platform.api.security.ScopeRef;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

/**
 * Which scope has authority over a location or an org unit (rule 21, core plan 25).
 *
 * <p>Restructuring needs authority over the <strong>container</strong>, never only the thing itself.
 * Otherwise a manager granted at one store could move that store under another org unit - hiding it from
 * its regional manager - or switch on {@code SELL} for it. The container of a location is its parent
 * location if it has one, else the org unit that operates it, else the organization; the container of an
 * org unit is its parent org unit, else the organization.
 *
 * <p>Stateless and free of Spring on purpose: the rule is the same for every caller, so it is tested in
 * milliseconds; the services do the {@code authorization.require} calls with what it returns.
 */
public final class ContainerPolicy {

    private ContainerPolicy() {
    }

    public static ScopeRef containerOfLocation(UUID organizationId, @Nullable UUID parentLocationId,
                                               @Nullable UUID operatedByOrgUnitId) {
        return LocationView.containerOf(organizationId, parentLocationId, operatedByOrgUnitId);
    }

    public static ScopeRef containerOfOrgUnit(UUID organizationId, @Nullable UUID parentOrgUnitId) {
        return parentOrgUnitId != null ? ScopeRef.orgUnit(parentOrgUnitId) : ScopeRef.organization(organizationId);
    }
}
