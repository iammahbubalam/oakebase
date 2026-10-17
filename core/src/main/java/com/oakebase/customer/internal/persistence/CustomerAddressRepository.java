package com.oakebase.customer.internal.persistence;

import com.oakebase.customer.internal.domain.CustomerAddress;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Module-private. */
public interface CustomerAddressRepository extends JpaRepository<CustomerAddress, UUID> {

    List<CustomerAddress> findByCustomerIdOrderByCreatedAtAsc(UUID customerId);

    /** Every address of these customers that has a map point - one query for a whole page (core plan 31). */
    @Query("select a from CustomerAddress a where a.customerId in :customerIds and a.latitude is not null")
    List<CustomerAddress> findPlacedByCustomerIdIn(@Param("customerIds") Collection<UUID> customerIds);
}
