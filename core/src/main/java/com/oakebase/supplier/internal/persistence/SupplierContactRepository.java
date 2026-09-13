package com.oakebase.supplier.internal.persistence;

import com.oakebase.supplier.internal.domain.SupplierContact;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/** Module-private. */
public interface SupplierContactRepository extends JpaRepository<SupplierContact, UUID> {

    List<SupplierContact> findBySupplierIdOrderByCreatedAtAsc(UUID supplierId);
}
