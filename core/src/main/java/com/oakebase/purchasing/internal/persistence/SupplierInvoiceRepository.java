package com.oakebase.purchasing.internal.persistence;

import com.oakebase.purchasing.internal.domain.SupplierInvoice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/** Module-private. */
public interface SupplierInvoiceRepository extends JpaRepository<SupplierInvoice, UUID> {
}
