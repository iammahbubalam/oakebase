package com.oakebase.organization.internal.service;

import com.oakebase.organization.api.WarehouseQuery;
import com.oakebase.organization.api.WarehouseView;
import com.oakebase.organization.internal.domain.Branch;
import com.oakebase.organization.internal.domain.Warehouse;
import com.oakebase.organization.internal.persistence.BranchRepository;
import com.oakebase.organization.internal.persistence.WarehouseRepository;
import com.oakebase.platform.api.DomainException;
import com.oakebase.shared.Code;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.oakebase.organization.internal.service.OrganizationError.WAREHOUSE_BRANCH_INACTIVE;
import static com.oakebase.organization.internal.service.OrganizationError.WAREHOUSE_CODE_TAKEN;
import static com.oakebase.organization.internal.service.OrganizationError.WAREHOUSE_NOT_FOUND;

/**
 * The transaction boundary for warehouses.
 *
 * <p>The leaf of the hierarchy, so archiving has nothing to check beneath it — until Phase 3,
 * when a warehouse holding stock must not be archivable. That test is written and disabled with a
 * TODO rather than forgotten.
 */
@Service
@Transactional(readOnly = true)
public class WarehouseService implements WarehouseQuery {

    private final WarehouseRepository warehouses;
    private final BranchRepository branches;

    WarehouseService(WarehouseRepository warehouses, BranchRepository branches) {
        this.warehouses = warehouses;
        this.branches = branches;
    }

    // ---------------------------------------------------------------- commands

    @Transactional
    public WarehouseView create(CreateWarehouseCommand command) {
        requireActiveBranch(command.branchId());
        requireCodeAvailable(command.branchId(), command.code());

        Warehouse warehouse = Warehouse.create(command.branchId(), command.code(),
                command.name(), command.type(), command.allowNegativeStock());

        return toView(warehouses.save(warehouse));
    }

    @Transactional
    public WarehouseView update(UUID id, UpdateWarehouseCommand command) {
        Warehouse warehouse = require(id);
        warehouse.update(command.name(), command.type(), command.allowNegativeStock());
        return toView(warehouse);
    }

    /**
     * TODO Phase 3: refuse while stock_balance holds a non-zero quantity for this warehouse.
     * Archiving a warehouse with stock in it would strand quantity the ledger still counts.
     */
    @Transactional
    public WarehouseView archive(UUID id) {
        Warehouse warehouse = require(id);
        warehouse.archive();
        return toView(warehouse);
    }

    @Transactional
    public WarehouseView activate(UUID id) {
        Warehouse warehouse = require(id);
        requireActiveBranch(warehouse.getBranchId());
        warehouse.activate();
        return toView(warehouse);
    }

    // ---------------------------------------------------------------- queries

    @Override
    public Optional<WarehouseView> findById(UUID id) {
        return warehouses.findById(id).map(WarehouseService::toView);
    }

    @Override
    public boolean existsAndActive(UUID id) {
        return warehouses.findById(id).filter(Warehouse::isActive).isPresent();
    }

    @Override
    public List<WarehouseView> findByBranch(UUID branchId) {
        return warehouses.findByBranchIdOrderByCodeAsc(branchId).stream()
                .map(WarehouseService::toView)
                .toList();
    }

    @Override
    public Optional<UUID> branchOf(UUID warehouseId) {
        return warehouses.findById(warehouseId).map(Warehouse::getBranchId);
    }

    /**
     * Inventory calls this before every issue. Absent or unknown means deny — the safe answer,
     * and never an exception, because a missing warehouse is a caller bug that should surface as
     * a refused movement rather than a 500 in the middle of a posting.
     */
    @Override
    public boolean allowsNegativeStock(UUID warehouseId) {
        return warehouses.findById(warehouseId)
                .map(Warehouse::isAllowNegativeStock)
                .orElse(false);
    }

    Warehouse require(UUID id) {
        return warehouses.findById(id)
                .orElseThrow(() -> DomainException.notFound(WAREHOUSE_NOT_FOUND, "warehouse", id));
    }

    // ---------------------------------------------------------------- helpers

    private void requireActiveBranch(UUID branchId) {
        boolean active = branches.findById(branchId).filter(Branch::isActive).isPresent();

        if (!active) {
            throw DomainException.conflict(WAREHOUSE_BRANCH_INACTIVE,
                    "branch " + branchId + " does not exist or is archived",
                    Map.of("branchId", branchId.toString()));
        }
    }

    private void requireCodeAvailable(UUID branchId, Code code) {
        if (warehouses.existsByBranchIdAndCode(branchId, code)) {
            throw DomainException.conflict(WAREHOUSE_CODE_TAKEN,
                    "warehouse code " + code + " is already used in this branch",
                    Map.of("code", code.value()));
        }
    }

    static WarehouseView toView(Warehouse warehouse) {
        return new WarehouseView(
                warehouse.getId(),
                warehouse.getBranchId(),
                warehouse.getCode(),
                warehouse.getName(),
                warehouse.getType(),
                warehouse.isAllowNegativeStock(),
                warehouse.getStatus(),
                warehouse.getVersion());
    }
}
