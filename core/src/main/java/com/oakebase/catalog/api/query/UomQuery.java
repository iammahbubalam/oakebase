package com.oakebase.catalog.api.query;

import com.oakebase.catalog.api.view.UomSummary;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Batch labels for units of measure (core plan 19a). Separate from {@link UomConverter}, which is
 * about converting quantities between units; this only names them.
 */
public interface UomQuery {

    /**
     * Code and name for each id that exists — in one query, however many ids (core plan 19a), so a
     * page of documents costs one lookup per referenced type, not one per row. Ids that do not exist
     * are simply absent from the map; an empty collection runs no query. No permission check, like
     * every published query here: the calling service has already authorized its caller for the
     * document that references these ids.
     */
    Map<UUID, UomSummary> summariesOf(Collection<UUID> ids);
}
