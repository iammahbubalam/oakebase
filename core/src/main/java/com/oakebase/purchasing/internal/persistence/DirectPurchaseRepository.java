package com.oakebase.purchasing.internal.persistence;

import com.oakebase.purchasing.internal.domain.DirectPurchase;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/** Module-private. */
public interface DirectPurchaseRepository extends JpaRepository<DirectPurchase, UUID> {
}
