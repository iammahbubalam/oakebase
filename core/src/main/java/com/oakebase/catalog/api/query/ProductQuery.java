package com.oakebase.catalog.api.query;

import com.oakebase.catalog.api.view.ProductView;

import java.util.Optional;
import java.util.UUID;

/**
 * What other modules may ask about products. Kept minimal — {@code inventory}, {@code purchasing}
 * and {@code sales} do not exist yet, so this grows to what they actually need in Phase 3 rather
 * than guessing now.
 */
public interface ProductQuery {

    Optional<ProductView> findById(UUID id);

    boolean existsAndActive(UUID id);

    Optional<UUID> organizationOf(UUID productId);

    Optional<UUID> baseUomOf(UUID productId);

    /** Inventory asks this before every movement (spec §8.4): a batch-tracked product requires one. */
    boolean isBatchTracked(UUID productId);
}
