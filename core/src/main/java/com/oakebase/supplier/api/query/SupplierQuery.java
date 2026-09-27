package com.oakebase.supplier.api.query;

import com.oakebase.supplier.api.view.SupplierSummary;
import com.oakebase.supplier.api.view.SupplierView;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * What other modules may ask about suppliers. Kept minimal — {@code purchasing} does not exist yet,
 * so this grows to what it actually needs in Phase 4 rather than guessing now. {@link #findById}
 * already carries everything plan 06 named as needed later (settlement details, payment terms), so
 * no narrower method is added speculatively ahead of a real caller.
 */
public interface SupplierQuery {

    Optional<SupplierView> findById(UUID id);

    boolean existsAndActive(UUID id);

    Optional<UUID> organizationOf(UUID supplierId);

    /**
     * Code and name for each id that exists — in one query, however many ids (core plan 19a), so a
     * page of documents costs one lookup per referenced type, not one per row. Ids that do not exist
     * are simply absent from the map; an empty collection runs no query. No permission check, like
     * every published query here: the calling service has already authorized its caller for the
     * document that references these ids.
     */
    Map<UUID, SupplierSummary> summariesOf(Collection<UUID> ids);
}
