package com.oakebase.organization.api.query;

import com.oakebase.organization.api.view.WarehouseView;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WarehouseQuery {

    Optional<WarehouseView> findById(UUID id);

    boolean existsAndActive(UUID id);

    List<WarehouseView> findByBranch(UUID branchId);

    /** The branch a warehouse belongs to — how inventory resolves a movement to its scope. */
    Optional<UUID> branchOf(UUID warehouseId);

    /**
     * Whether this warehouse may go below zero on hand. Inventory asks before every issue;
     * the default is deny.
     */
    boolean allowsNegativeStock(UUID warehouseId);
}
