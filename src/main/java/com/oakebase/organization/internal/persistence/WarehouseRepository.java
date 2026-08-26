package com.oakebase.organization.internal.persistence;

import com.oakebase.organization.internal.domain.Warehouse;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface WarehouseRepository extends JpaRepository<Warehouse, UUID> {

    Optional<Warehouse> findByBranchIdAndCode(UUID branchId, Code code);

    boolean existsByBranchIdAndCode(UUID branchId, Code code);

    List<Warehouse> findByBranchIdOrderByCodeAsc(UUID branchId);

    /** Guards archiving a branch that still has live warehouses. */
    boolean existsByBranchIdAndStatus(UUID branchId, LifecycleStatus status);
}
