package com.oakebase.organization.api.query;

import com.oakebase.organization.api.view.OrgUnitRef;
import com.oakebase.organization.api.view.OrgUnitView;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.Optional;
import java.util.UUID;

/** Org units, read-only, for every other module (core plan 25). No permission check — see {@link LocationQuery}. */
public interface OrgUnitQuery {

    Optional<OrgUnitView> findById(UUID id);

    /**
     * The org unit and every org unit beneath it, itself included - what "everything under this unit" means to
     * a report or a filter. One recursive query with the same depth cap as authorization; an unknown id gives an
     * empty set, so a filter on it matches nothing.
     */
    Set<UUID> subtreeIds(UUID orgUnitId);

    /** Code and name for each id that exists, in one query. See {@link LocationQuery#refsOf}. */
    Map<UUID, OrgUnitRef> refsOf(Collection<UUID> ids);
}
