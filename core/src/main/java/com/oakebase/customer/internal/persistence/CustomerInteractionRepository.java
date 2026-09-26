package com.oakebase.customer.internal.persistence;

import com.oakebase.customer.internal.domain.CustomerInteraction;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Module-private. */
public interface CustomerInteractionRepository extends JpaRepository<CustomerInteraction, UUID> {


    /**
     * Most recent first — the natural order for a relationship timeline. Keyset-paged by
     * (occurredAt, id), core plan 18. Two queries, not one {@code :after is null or ...}: Postgres cannot type a null timestamp parameter.
     */
    @Query("select i from CustomerInteraction i where i.customerId = :customerId order by i.occurredAt desc, i.id desc")
    List<CustomerInteraction> firstPage(UUID customerId, Limit limit);

    @Query("""
            select i from CustomerInteraction i where i.customerId = :customerId
              and (i.occurredAt < :afterAt or (i.occurredAt = :afterAt and i.id < :afterId))
            order by i.occurredAt desc, i.id desc""")
    List<CustomerInteraction> pageAfter(UUID customerId, Instant afterAt, UUID afterId, Limit limit);
}
