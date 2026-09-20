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

    /**
     * {@code catalog}'s own {@code product_shelf_life_required_if_tracked} CHECK already guarantees
     * this is present for a batch-tracked product — published so a caller creating a batch on that
     * product's behalf (plan 12's {@code BatchCommand.createIfAbsent}) can derive {@code expiresOn}
     * from it instead of leaving a batch with no expiry to sort last in every FEFO comparison.
     * Empty for an untracked product, which has no reason to declare one.
     */
    Optional<Integer> shelfLifeDaysOf(UUID productId);
}
