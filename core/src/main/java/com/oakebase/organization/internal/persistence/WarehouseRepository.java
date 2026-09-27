package com.oakebase.organization.internal.persistence;

import com.oakebase.organization.api.view.WarehouseSummary;
import com.oakebase.organization.internal.domain.Warehouse;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface WarehouseRepository extends JpaRepository<Warehouse, UUID> {

    Optional<Warehouse> findByOrganizationIdAndCode(UUID organizationId, Code code);

    boolean existsByOrganizationIdAndCode(UUID organizationId, Code code);

    List<Warehouse> findByOrganizationIdOrderByCodeAsc(UUID organizationId);

    /** Guards archiving an organization that still has live warehouses. */
    boolean existsByOrganizationIdAndStatus(UUID organizationId, LifecycleStatus status);

    /** Existence check without loading the aggregate. */
    boolean existsByIdAndStatus(UUID id, LifecycleStatus status);

    /**
     * Projections, not entities. Inventory asks these on the hot path of every stock movement;
     * loading a whole warehouse to read one column would be wasteful, and would put an entity in
     * the caller's hands that it has no business holding.
     */
    @Query("select w.organizationId from Warehouse w where w.id = :id")
    Optional<UUID> findOrganizationIdById(UUID id);

    @Query("select w.allowNegativeStock from Warehouse w where w.id = :id")
    Optional<Boolean> findAllowNegativeStockById(UUID id);

    /** Backs {@code summariesOf} — one {@code IN} query, the primary key serves it. */
    @Query("select new com.oakebase.organization.api.view.WarehouseSummary(e.id, e.code, e.name) from Warehouse e where e.id in :ids")
    List<WarehouseSummary> summariesByIdIn(Collection<UUID> ids);
}
