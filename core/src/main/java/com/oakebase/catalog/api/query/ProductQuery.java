package com.oakebase.catalog.api.query;

import com.oakebase.catalog.api.view.ProductSummary;
import com.oakebase.catalog.api.view.ProductView;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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

    /**
     * Code and name for each id that exists — in one query, however many ids (core plan 19a), so a
     * page of documents costs one lookup per referenced type, not one per row. Ids that do not exist
     * are simply absent from the map; an empty collection runs no query. No permission check, like
     * every published query here: the calling service has already authorized its caller for the
     * document that references these ids.
     */
    Map<UUID, ProductSummary> summariesOf(Collection<UUID> ids);

    /**
     * The base unit of each product that exists, in one query however many ids (core plan 30) - what a caller needs
     * to turn quantities entered in many units into one comparable figure. Ids that do not exist are absent from the
     * map; an empty collection runs no query. No permission check, like every published query here.
     */
    Map<UUID, UUID> baseUomsOf(Collection<UUID> productIds);

    /**
     * The category of each product that has one, in one query however many ids (core plan 43, X1c) - what a posting needs
     * to choose an account by product category. Products with no category, and ids that do not exist, are absent from the
     * map; an empty collection runs no query. No permission check, like every published query here.
     */
    Map<UUID, UUID> categoriesOf(Collection<UUID> productIds);

    /**
     * Which of these products are batch-tracked, in one query however many ids (core plan 30) - {@link #isBatchTracked} for a
     * collection. A product that is not batch-tracked, or does not exist, is simply absent; an empty collection runs no query.
     * No permission check, like every published query here.
     */
    Set<UUID> batchTrackedOf(Collection<UUID> productIds);
}
