package com.oakebase.organization.api.query;

import com.oakebase.organization.api.view.WarehouseView;
import java.util.List;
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
}
