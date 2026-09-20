package com.oakebase.purchasing.internal.persistence;

import com.oakebase.purchasing.internal.domain.DirectPurchase;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface DirectPurchaseRepository extends JpaRepository<DirectPurchase, UUID> {

    boolean existsByOrganizationIdAndReferenceNo(UUID organizationId, String referenceNo);

    @Query("select d.organizationId from DirectPurchase d where d.id = :id")
    Optional<UUID> findOrganizationIdById(UUID id);

    @Query("select d.warehouseId from DirectPurchase d where d.id = :id")
    Optional<UUID> findWarehouseIdById(UUID id);
}
