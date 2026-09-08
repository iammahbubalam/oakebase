package com.oakebase.customer.internal.persistence;

import com.oakebase.customer.internal.domain.CustomerContact;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/** Module-private. */
public interface CustomerContactRepository extends JpaRepository<CustomerContact, UUID> {

    List<CustomerContact> findByCustomerIdOrderByCreatedAtAsc(UUID customerId);
}
