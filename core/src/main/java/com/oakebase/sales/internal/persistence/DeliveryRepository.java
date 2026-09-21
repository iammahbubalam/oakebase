package com.oakebase.sales.internal.persistence;

import com.oakebase.sales.internal.domain.Delivery;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/** Module-private. */
public interface DeliveryRepository extends JpaRepository<Delivery, UUID> {
}
