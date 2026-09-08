package com.oakebase.supplier.api.query;

import com.oakebase.supplier.api.view.SupplierView;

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
}
