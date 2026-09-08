package com.oakebase.customer.api.query;

import com.oakebase.customer.api.view.CustomerView;

import java.util.Optional;
import java.util.UUID;

/**
 * What other modules may ask about customers. Kept minimal — {@code sales} does not exist yet, so
 * this grows to what it actually needs in Phase 5 rather than guessing now.
 */
public interface CustomerQuery {

    Optional<CustomerView> findById(UUID id);

    boolean existsAndActive(UUID id);

    Optional<UUID> organizationOf(UUID customerId);
}
