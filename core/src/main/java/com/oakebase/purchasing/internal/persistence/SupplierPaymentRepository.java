package com.oakebase.purchasing.internal.persistence;

import com.oakebase.purchasing.internal.domain.SupplierPayment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface SupplierPaymentRepository extends JpaRepository<SupplierPayment, UUID> {

    boolean existsByOrganizationIdAndPaymentNo(UUID organizationId, String paymentNo);

    @Query("select p.organizationId from SupplierPayment p where p.id = :id")
    Optional<UUID> findOrganizationIdById(UUID id);
}
