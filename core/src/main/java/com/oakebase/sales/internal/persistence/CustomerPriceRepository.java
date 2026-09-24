package com.oakebase.sales.internal.persistence;

import com.oakebase.sales.internal.domain.CustomerPrice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface CustomerPriceRepository extends JpaRepository<CustomerPrice, UUID> {

    /** The price in force at {@code at}: the newest row not after it. Served by
     *  {@code customer_price_once_per_moment}. */
    Optional<CustomerPrice> findFirstByCustomerIdAndProductIdAndUomIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
            UUID customerId, UUID productId, UUID uomId, Instant at);

    /** A customer's whole price history, newest first. */
    List<CustomerPrice> findByCustomerIdOrderByProductIdAscEffectiveFromDesc(UUID customerId);

    boolean existsByCustomerIdAndProductIdAndUomIdAndEffectiveFrom(UUID customerId, UUID productId,
                                                                   UUID uomId, Instant effectiveFrom);
}
