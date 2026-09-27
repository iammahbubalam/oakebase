package com.oakebase.organization.internal.service;

import com.oakebase.organization.api.query.WarehouseQuery;
import com.oakebase.organization.api.view.WarehouseSummary;
import com.oakebase.organization.api.view.WarehouseView;
import com.oakebase.organization.internal.domain.Warehouse;
import com.oakebase.organization.internal.permission.OrganizationPermission;
import com.oakebase.organization.internal.persistence.OrganizationRepository;
import com.oakebase.organization.internal.persistence.WarehouseRepository;
import com.oakebase.organization.internal.service.command.CreateWarehouseCommand;
import com.oakebase.organization.internal.service.command.UpdateWarehouseCommand;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.oakebase.organization.internal.error.OrganizationError.WAREHOUSE_ORGANIZATION_INACTIVE;
import static com.oakebase.organization.internal.error.OrganizationError.WAREHOUSE_CODE_TAKEN;
import static com.oakebase.organization.internal.error.OrganizationError.WAREHOUSE_NOT_FOUND;

/**
 * The transaction boundary for warehouses.
 *
 * <p>The leaf of the hierarchy, so archiving has nothing to check beneath it — until Phase 3,
 * when a warehouse still holding stock must not be archivable.
 *
 * <p><strong>There is no test for that yet, and none can be written here.</strong> An earlier
 * version of this comment claimed one existed, disabled — it did not. The check needs
 * {@code stock_balance}, which {@code inventory} creates in Phase 3, so the rule, its error code
 * and its test all arrive together with the table they depend on. It is tracked on
 * {@link #archive(UUID)} and in {@code docs/PROGRESS.md}, not by a comment asserting coverage that
 * does not exist.
 */
@Service
@Transactional(readOnly = true)
public class WarehouseService implements WarehouseQuery {

    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final WarehouseRepository warehouses;
    private final OrganizationRepository organizations;

    private final IdempotencyGuard idempotency;

    WarehouseService(WarehouseRepository warehouses, OrganizationRepository organizations,
                     AuthorizationService authorization, AuditLog audit,
                     IdempotencyGuard idempotency) {
        this.idempotency = idempotency;
        this.authorization = authorization;
        this.audit = audit;
        this.warehouses = warehouses;
        this.organizations = organizations;
    }


    /**
     * Checked at the application service, never in the controller — scheduled jobs and event
     * handlers never pass through a filter chain.
     *
     * <p>Published {@code api/query} methods deliberately do not check: they are a module-to-module
     * contract, called on behalf of a caller the other module has already authorized.
     *
     * <p><strong>Audits the denial.</strong> {@link AuthorizationService#require} writes
     * {@code SECURITY.PERMISSION_DENIED} on every refusal; this method denies through {@code has()}
     * instead, specifically so an out-of-scope caller gets the same 404 an absent id would (rule
     * 16) rather than the 403 {@code require} throws. That downgrade silently took the audit trail
     * with it. Found by the definition-of-done audit, 2026-09-06.
     */
    private void requireRead(UUID warehouseId) {
        // 404, not 403 — a 403 confirms the warehouse exists (rule 16).
        if (!authorization.has(OrganizationPermission.WAREHOUSE_READ,
                ScopeRef.warehouse(warehouseId))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", warehouseId,
                    Map.of("permission", OrganizationPermission.WAREHOUSE_READ.code(),
                            "scopeType", "WAREHOUSE",
                            "principal", authorization.current().id().toString()));
            throw new DomainException(WAREHOUSE_NOT_FOUND,
                    "No warehouse with id " + warehouseId + ".");
        }
    }

    private void requireManage(UUID warehouseId) {
        requireRead(warehouseId);
        authorization.require(OrganizationPermission.WAREHOUSE_MANAGE,
                ScopeRef.warehouse(warehouseId));
    }

    /**
     * The controller's list, filtered to what the caller can actually see.
     *
     * <p>Was a blanket {@code authorization.require(WAREHOUSE_READ, organization scope)} — refusing
     * everyone except an org-wide holder, so a user holding {@code WAREHOUSE_READ} only at their own
     * warehouse got a 403 listing the one warehouse they actually have. Filtering per row mirrors
     * {@code BranchService.listFor} and {@code OrganizationService.findAll}; scope inheritance in
     * {@code AuthorizationService.has} means an organization-wide grant still sees everything.
     *
     * <p><strong>That first fix introduced an N+1</strong> — see {@code BranchService.listFor},
     * which had the identical defect and the identical fix. Every warehouse here already belongs
     * to {@code organizationId}; checking the org-wide grant once answers the common case in one
     * query, and the per-row fallback asks for an exact match with no ancestor to resolve, so it
     * costs nothing further.
     */
    @Transactional(readOnly = true)
    public List<WarehouseView> listFor(UUID organizationId) {
        List<WarehouseView> all = findByOrganization(organizationId);

        if (authorization.has(OrganizationPermission.WAREHOUSE_READ,
                ScopeRef.organization(organizationId))) {
            return all;
        }

        CurrentUser caller = authorization.current();
        return all.stream()
                .filter(warehouse -> caller.holds(OrganizationPermission.WAREHOUSE_READ,
                        ScopeRef.warehouse(warehouse.id()), Set.of()))
                .toList();
    }

    // ---------------------------------------------------------------- commands

    /**
     * {@link #create} accepting an optional {@code Idempotency-Key} (core plan 19e): with a key, a
     * retry returns the first call's stored response instead of creating a duplicate or answering
     * that the code is taken; without one, exactly {@link #create}.
     */
    @Transactional
    public IdempotentResult<WarehouseView> create(@Nullable String idempotencyKey, CreateWarehouseCommand command) {
        return idempotency.executeOptional("organization.warehouse.create", idempotencyKey, authorization.current().id(),
                command, 201, WarehouseView.class, () -> create(command));
    }

    @Transactional
    public WarehouseView create(CreateWarehouseCommand command) {
        // At the organization: a warehouse that does not exist yet has no scope of its own.
        authorization.require(OrganizationPermission.WAREHOUSE_MANAGE,
                ScopeRef.organization(command.organizationId()));
        requireActiveOrganization(command.organizationId());
        requireCodeAvailable(command.organizationId(), command.code());

        Warehouse warehouse = Warehouse.create(command.organizationId(), command.code(),
                command.name(), command.type(), command.allowNegativeStock());

        return toView(warehouses.save(warehouse));
    }

    @Transactional
    /*
     * @param expectedVersion the version the caller's {@code If-Match} named. Compared here, inside
     *                        the writing transaction, because a comparison made in an earlier
     *                        read-only transaction cannot see a change committed between the two —
     *                        which is how two concurrent edits both used to succeed.
     */
    public WarehouseView update(UUID id, long expectedVersion, UpdateWarehouseCommand command) {
        requireManage(id);
        Warehouse warehouse = require(id);
        warehouse.requireVersion(expectedVersion);
        warehouse.update(command.name(), command.type(), command.allowNegativeStock());
        warehouses.flush();
        return toView(warehouse);
    }

    /**
     * Archives a warehouse.
     *
     * <p><strong>Phase 3 must add: refuse while {@code stock_balance} holds a non-zero quantity for
     * this warehouse.</strong> Archiving one with stock in it strands quantity the ledger still
     * counts — the balance stays real and the place it lives becomes invisible, which is precisely
     * the drift between operational view and ledger that this architecture exists to prevent.
     *
     * <p>Not implemented now because {@code stock_balance} does not exist until {@code inventory}
     * lands, and a guard against a table that is not there cannot be tested. When the table
     * arrives, this needs an {@code ORGANIZATION.WAREHOUSE_HAS_STOCK} code and a test that seeds a
     * balance row and asserts the refusal.
     */
    @Transactional
    public WarehouseView archive(UUID id) {
        requireManage(id);
        Warehouse warehouse = require(id);
        warehouse.archive();
        warehouses.flush();
        return toView(warehouse);
    }

    @Transactional
    public WarehouseView activate(UUID id) {
        requireManage(id);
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
        requireRead(id);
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

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, WarehouseSummary> summariesOf(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return warehouses.summariesByIdIn(Set.copyOf(ids)).stream()
                .collect(Collectors.toMap(WarehouseSummary::id, summary -> summary));
    }
}
