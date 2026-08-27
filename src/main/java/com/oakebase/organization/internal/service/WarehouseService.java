package com.oakebase.organization.internal.service;

import com.oakebase.organization.internal.service.command.CreateWarehouseCommand;
import com.oakebase.organization.internal.service.command.UpdateWarehouseCommand;
import com.oakebase.organization.api.query.WarehouseQuery;
import com.oakebase.organization.api.view.WarehouseView;
import com.oakebase.organization.internal.domain.Warehouse;
import com.oakebase.organization.internal.persistence.OrganizationRepository;
import com.oakebase.organization.internal.persistence.WarehouseRepository;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.oakebase.organization.internal.error.OrganizationError.WAREHOUSE_ORGANIZATION_INACTIVE;
import static com.oakebase.organization.internal.error.OrganizationError.WAREHOUSE_CODE_TAKEN;
import static com.oakebase.organization.internal.error.OrganizationError.WAREHOUSE_NOT_FOUND;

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
    private final OrganizationRepository organizations;

    WarehouseService(WarehouseRepository warehouses, OrganizationRepository organizations) {
        this.warehouses = warehouses;
        this.organizations = organizations;
    }

    // ---------------------------------------------------------------- commands

    @Transactional
    public WarehouseView create(CreateWarehouseCommand command) {
        requireActiveOrganization(command.organizationId());
        requireCodeAvailable(command.organizationId(), command.code());

        Warehouse warehouse = Warehouse.create(command.organizationId(), command.code(),
                command.name(), command.type(), command.allowNegativeStock());

        return toView(warehouses.save(warehouse));
    }

    @Transactional
    public WarehouseView update(UUID id, UpdateWarehouseCommand command) {
        Warehouse warehouse = require(id);
        warehouse.update(command.name(), command.type(), command.allowNegativeStock());
        warehouses.flush();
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
        warehouses.flush();
        return toView(warehouse);
    }

    @Transactional
    public WarehouseView activate(UUID id) {
        Warehouse warehouse = require(id);
        requireActiveOrganization(warehouse.getOrganizationId());
        warehouse.activate();
        warehouses.flush();
        return toView(warehouse);
    }

    // ---------------------------------------------------------------- queries

    @Override
    public Optional<WarehouseView> findById(UUID id) {
        return warehouses.findById(id).map(WarehouseService::toView);
    }

    @Override
    public boolean existsAndActive(UUID id) {
        return warehouses.existsByIdAndStatus(id, LifecycleStatus.ACTIVE);
    }

    @Override
    public List<WarehouseView> findByOrganization(UUID organizationId) {
        return warehouses.findByOrganizationIdOrderByCodeAsc(organizationId).stream()
                .map(WarehouseService::toView)
                .toList();
    }

    @Override
    public Optional<UUID> organizationOf(UUID warehouseId) {
        return warehouses.findOrganizationIdById(warehouseId);
    }

    /**
     * Inventory calls this before every issue. Absent or unknown means deny — the safe answer,
     * and never an exception, because a missing warehouse is a caller bug that should surface as
     * a refused movement rather than a 500 in the middle of a posting.
     */
    @Override
    public boolean allowsNegativeStock(UUID warehouseId) {
        return warehouses.findAllowNegativeStockById(warehouseId).orElse(false);
    }

    /**
     * The read a controller needs: the view, or a 404. Keeps error codes out of the web layer —
     * a controller that constructs its own {@code NOT_FOUND} is a second place the taxonomy can
     * drift.
     */
    public WarehouseView getById(UUID id) {
        return toView(require(id));
    }

    private Warehouse require(UUID id) {
        return warehouses.findById(id)
                .orElseThrow(() -> DomainException.notFound(WAREHOUSE_NOT_FOUND, "warehouse", id));
    }

    // ---------------------------------------------------------------- helpers

    private void requireActiveOrganization(UUID organizationId) {
        if (!organizations.existsByIdAndStatus(organizationId, LifecycleStatus.ACTIVE)) {
            throw DomainException.conflict(WAREHOUSE_ORGANIZATION_INACTIVE,
                    "organization " + organizationId + " does not exist or is archived",
                    Map.of("organizationId", organizationId.toString()));
        }
    }

    private void requireCodeAvailable(UUID organizationId, Code code) {
        if (warehouses.existsByOrganizationIdAndCode(organizationId, code)) {
            throw DomainException.conflict(WAREHOUSE_CODE_TAKEN,
                    "warehouse code " + code + " is already used in this organization",
                    Map.of("code", code.value()));
        }
    }

    private static WarehouseView toView(Warehouse warehouse) {
        return new WarehouseView(
                warehouse.getId(),
                warehouse.getOrganizationId(),
                warehouse.getCode(),
                warehouse.getName(),
                warehouse.getType(),
                warehouse.isAllowNegativeStock(),
                warehouse.getStatus(),
                warehouse.getVersion());
    }
}
