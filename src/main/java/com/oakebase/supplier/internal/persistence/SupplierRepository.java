package com.oakebase.supplier.internal.persistence;

import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import com.oakebase.supplier.internal.domain.Supplier;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface SupplierRepository extends JpaRepository<Supplier, UUID> {

    boolean existsByOrganizationIdAndCode(UUID organizationId, Code code);

    boolean existsByOrganizationIdAndBin(UUID organizationId, String bin);

    List<Supplier> findByOrganizationIdOrderByCodeAsc(UUID organizationId);

    boolean existsByIdAndStatus(UUID id, LifecycleStatus status);

    @Query("select s.organizationId from Supplier s where s.id = :id")
    Optional<UUID> findOrganizationIdById(UUID id);
}
