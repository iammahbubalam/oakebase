package com.oakebase.customer.internal.persistence;

import com.oakebase.customer.internal.domain.CustomerInteraction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/** Module-private. */
public interface CustomerInteractionRepository extends JpaRepository<CustomerInteraction, UUID> {

    /** Most recent first — the natural order for a relationship timeline. */
    List<CustomerInteraction> findByCustomerIdOrderByOccurredAtDesc(UUID customerId);
}
