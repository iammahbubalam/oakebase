package com.oakebase.organization.api.query;

import com.oakebase.organization.api.view.LocationReach;
import com.oakebase.platform.api.security.ScopeRef;

import java.util.Collection;
import java.util.UUID;

/**
 * Which locations a set of grants reaches — one query for a whole list, instead of one authorization
 * check per row (core plan 25).
 *
 * <p>Pure: it takes the scopes and reads nothing about the caller, so it needs no security context and
 * can be tested with nothing but SQL. A caller builds the scopes with
 * {@code CurrentUser.scopesHolding(permissions)} and handles a super admin before asking. It must agree
 * with {@code AuthorizationService.has} for every location — {@code ReachEqualsHasIT} proves it.
 *
 * <p>The rule, which is also the authorization rule: a grant at an <strong>organization</strong> reaches
 * every location; at an <strong>org unit</strong>, every location whose effective org unit is that unit
 * or one beneath it; at a <strong>location</strong>, that location and every location beneath it.
 */
public interface LocationReachQuery {

    /**
     * @param scopes ORGANIZATION, ORG_UNIT and LOCATION scopes of any organization; scopes belonging to
     *               another organization reach nothing here
     */
    LocationReach within(UUID organizationId, Collection<ScopeRef> scopes);
}
