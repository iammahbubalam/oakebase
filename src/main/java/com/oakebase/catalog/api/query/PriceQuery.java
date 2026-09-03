package com.oakebase.catalog.api.query;

import com.oakebase.catalog.api.view.PriceView;

import java.util.Optional;
import java.util.UUID;

/** What other modules may ask about a product's current price. {@code sales} needs this in Phase 5. */
public interface PriceQuery {

    Optional<PriceView> find(UUID organizationId, UUID productId);
}
