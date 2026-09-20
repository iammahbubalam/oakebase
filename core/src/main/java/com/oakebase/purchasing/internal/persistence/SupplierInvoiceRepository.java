package com.oakebase.purchasing.internal.persistence;

import com.oakebase.purchasing.internal.domain.SupplierInvoice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface SupplierInvoiceRepository extends JpaRepository<SupplierInvoice, UUID> {

    boolean existsByOrganizationIdAndInvoiceNo(UUID organizationId, String invoiceNo);

    boolean existsBySupplierIdAndSupplierInvoiceNo(UUID supplierId, String supplierInvoiceNo);

    @Query("select i.organizationId from SupplierInvoice i where i.id = :id")
    Optional<UUID> findOrganizationIdById(UUID id);
}
