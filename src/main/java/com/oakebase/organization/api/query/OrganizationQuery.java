package com.oakebase.organization.api.query;

import com.oakebase.organization.api.view.OrganizationView;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

/**
 * Read access to organizations, for other modules.
 *
 * <p>The whole published surface. There is no way in here to change anything — a module that
 * needs an organization changed is a module with a design problem.
 */
public interface OrganizationQuery {

    Optional<OrganizationView> findById(UUID id);

    /** Cheap existence check for a foreign key this module does not enforce. */
    boolean existsAndActive(UUID id);

    /**
     * The zone a business day ends in. Accounting needs it to decide which fiscal period a
     * timestamp belongs to; without it, period boundaries silently run on UTC.
     */
    ZoneId timezoneOf(UUID id);
}
