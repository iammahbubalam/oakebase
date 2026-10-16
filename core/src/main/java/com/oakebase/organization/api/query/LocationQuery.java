package com.oakebase.organization.api.query;

import com.oakebase.organization.api.view.LocationRef;
import com.oakebase.organization.api.view.LocationView;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Locations, read-only, for every other module (core plan 25). No permission check, like every published
 * query here: the calling service has already authorized its caller.
 */
public interface LocationQuery {

    /** The location with its capabilities and the org unit that answers for it, or empty. */
    Optional<LocationView> findById(UUID id);

    /**
     * Each id that exists, with capabilities and effective org unit, in a fixed number of queries however
     * many ids there are. Ids that do not exist are absent from the map; an empty collection runs no query.
     */
    Map<UUID, LocationView> findAllById(Collection<UUID> ids);

    /**
     * The organization's ordinary locations by code, archived ones included - the system "In transit"
     * location is never listed (use {@link #transitOf}). Callers narrow it to what they may show.
     */
    List<LocationView> findByOrganization(UUID organizationId);

    /**
     * Code and name for each id that exists — in one query, however many ids, so a page of documents
     * costs one lookup, not one per row. Absent ids are simply missing from the map; an empty
     * collection runs no query.
     */
    Map<UUID, LocationRef> refsOf(Collection<UUID> ids);

    /** The organization's system "In transit" location, or empty if the organization has none. */
    Optional<LocationView> transitOf(UUID organizationId);

    /**
     * Holds the location against being archived until the caller's transaction ends, and says whether it is
     * active <em>now</em> - read from the locked row (core plan 25). A command that is about to make a location
     * "in use" (stock arriving, stock set aside, a new order, a transfer) calls this, so it and an archive cannot
     * both succeed: whichever comes second sees what the first committed. Must run inside the caller's write
     * transaction; any number of writers may hold the same location at once.
     */
    boolean holdActive(UUID locationId);
}
