package com.oakebase.supplier.internal.persistence;

import com.oakebase.supplier.internal.domain.SupplierAddress;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/** Module-private. */
public interface SupplierAddressRepository extends JpaRepository<SupplierAddress, UUID> {

    List<SupplierAddress> findBySupplierIdOrderByCreatedAtAsc(UUID supplierId);
}
