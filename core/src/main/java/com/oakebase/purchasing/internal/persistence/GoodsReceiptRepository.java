package com.oakebase.purchasing.internal.persistence;

import com.oakebase.purchasing.internal.domain.GoodsReceipt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface GoodsReceiptRepository extends JpaRepository<GoodsReceipt, UUID> {

    boolean existsByOrganizationIdAndGrnNo(UUID organizationId, String grnNo);

    boolean existsByReversalOfId(UUID reversalOfId);

    @Query("select r.organizationId from GoodsReceipt r where r.id = :id")
    Optional<UUID> findOrganizationIdById(UUID id);

    @Query("select r.warehouseId from GoodsReceipt r where r.id = :id")
    Optional<UUID> findWarehouseIdById(UUID id);

    /** {@code SupplierInvoiceService} confirms a GRN line it's about to bill belongs to a receipt
     *  from the same supplier as the invoice — since a supplier row is itself organization-scoped
     *  (validated at every write), a supplier match here transitively proves an organization match
     *  too, so no separate organization lookup is needed. */
    @Query("select r.supplierId from GoodsReceipt r where r.id = :id")
    Optional<UUID> findSupplierIdById(UUID id);
}
