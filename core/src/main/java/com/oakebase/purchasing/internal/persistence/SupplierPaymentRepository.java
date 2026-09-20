package com.oakebase.purchasing.internal.persistence;

import com.oakebase.purchasing.internal.domain.SupplierPayment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/** Module-private. */
public interface SupplierPaymentRepository extends JpaRepository<SupplierPayment, UUID> {
}
