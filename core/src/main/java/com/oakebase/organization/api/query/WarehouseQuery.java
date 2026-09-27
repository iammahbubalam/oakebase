package com.oakebase.organization.api.query;

import com.oakebase.organization.api.view.WarehouseSummary;
import com.oakebase.organization.api.view.WarehouseView;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface WarehouseQuery {

    Optional<WarehouseView> findById(UUID id);

    boolean existsAndActive(UUID id);

    List<WarehouseView> findByOrganization(UUID organizationId);

    /**
     * The organization a warehouse belongs to — how inventory resolves a movement to its scope.
     *
     * <p>There is no {@code branchOf}: a warehouse has no branch, not even optionally. Branch and
     * warehouse are siblings under an organization, and which branch a transaction is recorded
     * under is a fact carried by the transaction, never by the warehouse.
     */
    Optional<UUID> organizationOf(UUID warehouseId);

    /**
     * Whether this warehouse may go below zero on hand. Inventory asks before every issue;
     * the default is deny.
     */
    boolean allowsNegativeStock(UUID warehouseId);

    /**
     * Code and name for each id that exists — in one query, however many ids (core plan 19a), so a
     * page of documents costs one lookup per referenced type, not one per row. Ids that do not exist
     * are simply absent from the map; an empty collection runs no query. No permission check, like
     * every published query here: the calling service has already authorized its caller for the
     * document that references these ids.
     */
    Map<UUID, WarehouseSummary> summariesOf(Collection<UUID> ids);
}
