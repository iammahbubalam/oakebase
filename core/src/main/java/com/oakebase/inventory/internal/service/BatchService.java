package com.oakebase.inventory.internal.service;

import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.inventory.api.command.BatchCommand;
import com.oakebase.inventory.api.query.BatchQuery;
import com.oakebase.inventory.api.query.ReservationQuery;
import com.oakebase.inventory.api.type.BatchStatus;
import com.oakebase.inventory.api.view.BatchView;
import com.oakebase.inventory.internal.domain.Batch;
import com.oakebase.inventory.internal.permission.InventoryPermission;
import com.oakebase.inventory.internal.persistence.BatchRepository;
import com.oakebase.inventory.internal.service.command.CreateBatchCommand;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.web.Cursor;
import com.oakebase.platform.api.web.CursorPage;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.oakebase.inventory.internal.error.InventoryError.BATCH_ATTRIBUTES_MISMATCH;
import static com.oakebase.inventory.internal.error.InventoryError.BATCH_NOT_FOUND;
import static com.oakebase.inventory.internal.error.InventoryError.BATCH_NO_TAKEN;
import static com.oakebase.inventory.internal.error.InventoryError.PRODUCT_INACTIVE;

/**
 * The transaction boundary for batches. Separate from {@link InventoryService} — a batch has no
 * warehouse of its own, only a product, so its authorization resolves indirectly through
 * {@code ProductQuery.organizationOf} rather than the {@code WAREHOUSE} scope every stock command
 * uses. Plan 09's "Permissions": {@code INVENTORY.ADJUST} covers batch create/block/activate too,
 * the same "managing a sub-resource falls under the one permission that manages its parent"
 * reasoning {@code catalog}/{@code supplier}/{@code customer} already use.
 *
 * <p>Also implements {@link BatchCommand} (plan 12) — {@link #createIfAbsent} is the one method on
 * this class that does <strong>not</strong> go through {@link #requireManageable}: it is a
 * published module-to-module contract, not an HTTP-facing command, and the caller (purchasing) has
 * already authorized its own action. See {@link BatchCommand}'s own javadoc for why delegating to
 * {@link #create} here would be wrong.
 */
@Service
@Transactional(readOnly = true)
public class BatchService implements BatchQuery, BatchCommand {

    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final BatchRepository batches;
    private final ProductQuery products;
    private final ReservationQuery reservations;

    private final IdempotencyGuard idempotency;

    BatchService(BatchRepository batches, ProductQuery products,
                AuthorizationService authorization, AuditLog audit, ReservationQuery reservations,
                 IdempotencyGuard idempotency) {
        this.idempotency = idempotency;
        this.batches = batches;
        this.products = products;
        this.authorization = authorization;
        this.audit = audit;
        this.reservations = reservations;
    }

    /**
     * Loads and authorizes in one step, the same shape as {@code SupplierService.requireReadable}:
     * there is no {@code BATCH} scope type, so the only way to learn a batch's scope is to resolve
     * its product's organization and read the row first. Audits the denial (rule 16's 404, not
     * 403, plus the audit trail that downgrade has twice now been found missing elsewhere).
     */
    private Batch requireReadable(UUID batchId) {
        Batch batch = batches.findById(batchId)
                .orElseThrow(() -> DomainException.notFound(BATCH_NOT_FOUND, "batch", batchId));
        UUID organizationId = products.organizationOf(batch.getProductId()).orElse(null);
        if (organizationId == null
                || !authorization.has(InventoryPermission.READ, ScopeRef.organization(organizationId))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", batchId,
                    Map.of("permission", InventoryPermission.READ.code(),
                            "scopeType", "ORGANIZATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(BATCH_NOT_FOUND, "batch", batchId);
        }
        return batch;
    }

    private Batch requireManageable(UUID batchId) {
        Batch batch = requireReadable(batchId);
        UUID organizationId = products.organizationOf(batch.getProductId()).orElseThrow();
        authorization.require(InventoryPermission.ADJUST, ScopeRef.organization(organizationId));
        return batch;
    }

    // ---------------------------------------------------------------- commands

    /**
     * {@link #create} accepting an optional {@code Idempotency-Key} (core plan 19e): with a key, a
     * retry returns the first call's stored response instead of creating a duplicate or answering
     * that the code is taken; without one, exactly {@link #create}.
     */
    @Transactional
    public IdempotentResult<BatchView> create(@Nullable String idempotencyKey, CreateBatchCommand command) {
        return idempotency.executeOptional("inventory.batch.create", idempotencyKey, authorization.current().id(),
                command, 201, BatchView.class, () -> create(command));
    }

    @Transactional
    public BatchView create(CreateBatchCommand command) {
        UUID organizationId = products.organizationOf(command.productId())
                .filter(_ -> products.existsAndActive(command.productId()))
                .orElseThrow(() -> DomainException.conflict(PRODUCT_INACTIVE,
                        "product " + command.productId() + " does not exist or is archived",
                        Map.of("productId", command.productId().toString())));
        // No existing resource to hide behind a 404 yet — a direct require, same as
        // WarehouseService.create's WAREHOUSE_MANAGE check at organization scope.
        authorization.require(InventoryPermission.ADJUST, ScopeRef.organization(organizationId));
        requireBatchNoAvailable(command.productId(), command.batchNo());

        Batch batch = Batch.create(command.productId(), command.batchNo(),
                command.manufacturedOn(), command.expiresOn());
        return toView(batches.save(batch));
    }

    @Override
    @Transactional
    public BatchView createIfAbsent(UUID productId, String batchNo, LocalDate manufacturedOn,
                                    LocalDate expiresOn) {
        LocalDate effectiveExpiresOn = expiresOn != null ? expiresOn
                : manufacturedOn == null ? null
                : products.shelfLifeDaysOf(productId).map(manufacturedOn::plusDays).orElse(null);

        batches.insertIfAbsent(productId, batchNo, manufacturedOn, effectiveExpiresOn);
        Batch existing = batches.findByProductIdAndBatchNo(productId, batchNo)
                .orElseThrow(() -> new IllegalStateException(
                        "batch vanished between insert and read: " + productId + "/" + batchNo));

        if (!Objects.equals(existing.getManufacturedOn(), manufacturedOn)
                || !Objects.equals(existing.getExpiresOn(), effectiveExpiresOn)) {
            throw new DomainException(BATCH_ATTRIBUTES_MISMATCH,
                    "batch " + batchNo + " for product " + productId + " already exists with "
                            + "manufacturedOn=" + existing.getManufacturedOn() + ", expiresOn="
                            + existing.getExpiresOn() + " — requested manufacturedOn="
                            + manufacturedOn + ", expiresOn=" + effectiveExpiresOn,
                    Map.of("batchNo", batchNo));
        }
        return toView(existing);
    }

    @Transactional
    public BatchView block(UUID id) {
        Batch batch = requireManageable(id);
        batch.block();
        batches.flush();
        surfaceStrandedReservations(id);
        return toView(batch);
    }

    /**
     * A recall's first question is which open orders it affects. This does not release anything —
     * a human must re-allocate and tell the customer — it only makes the holds discoverable rather
     * than invisible until each one's own, possibly much-later, {@code expires_at} (plan 11).
     */
    private void surfaceStrandedReservations(UUID batchId) {
        int stranded = reservations.findActiveByBatch(batchId).size();
        if (stranded > 0) {
            audit.record("INVENTORY.BATCH_BLOCKED_WITH_OPEN_RESERVATIONS", "BATCH", batchId,
                    Map.of("strandedReservations", stranded));
        }
    }

    @Transactional
    public BatchView activate(UUID id) {
        Batch batch = requireManageable(id);
        batch.activate();
        batches.flush();
        return toView(batch);
    }

    // ---------------------------------------------------------------- queries

    public BatchView getById(UUID id) {
        return toView(requireReadable(id));
    }

    /**
     * All-or-nothing by the product's organization, same shape as {@code SupplierService.listFor}:
     * a caller without {@code INVENTORY.READ} there sees an empty list, not a 403.
     *
     * <p>Defaults to {@code ACTIVE} only. A product accumulates one {@code EXPIRED} batch per
     * production run forever ({@code EXPIRED} is terminal, never deleted), so an unfiltered list
     * grows without bound; {@code includeInactive} is the deliberate opt-in for the rare caller
     * that wants the history.
     */
    @Transactional(readOnly = true)
    public CursorPage<BatchView> listFor(UUID productId, boolean includeInactive, String cursor, int limit) {
        UUID organizationId = products.organizationOf(productId).orElse(null);
        if (organizationId == null
                || !authorization.has(InventoryPermission.READ, ScopeRef.organization(organizationId))) {
            return CursorPage.empty();
        }
        int size = Cursor.limit(limit);
        List<String> after = Cursor.decode(cursor, "batches", 2);
        BatchStatus status = includeInactive ? null : BatchStatus.ACTIVE;
        List<com.oakebase.inventory.internal.domain.Batch> fetched = after == null
                ? batches.firstPage(productId, status, BatchRepository.NO_EXPIRY, Limit.of(size + 1))
                : batches.pageAfter(productId, status, BatchRepository.NO_EXPIRY,
                        Cursor.key(after.get(0), LocalDate::parse), Cursor.uuid(after.get(1)), Limit.of(size + 1));
        return CursorPage.of(fetched, size, BatchService::toView, last -> Cursor.encode("batches",
                last.getExpiresOn() == null ? BatchRepository.NO_EXPIRY : last.getExpiresOn(), last.getId()));
    }

    @Override
    public Optional<BatchView> findById(UUID id) {
        return batches.findById(id).map(BatchService::toView);
    }

    @Override
    public boolean existsAndActive(UUID id) {
        return batches.findStatusById(id).map(status -> status == BatchStatus.ACTIVE).orElse(false);
    }

    // ---------------------------------------------------------------- helpers

    private void requireBatchNoAvailable(UUID productId, String batchNo) {
        if (batches.existsByProductIdAndBatchNo(productId, batchNo)) {
            throw DomainException.conflict(BATCH_NO_TAKEN,
                    "batch " + batchNo + " already exists for product " + productId,
                    Map.of("batchNo", batchNo));
        }
    }

    private static BatchView toView(Batch batch) {
        return new BatchView(
                batch.getId(),
                batch.getProductId(),
                batch.getBatchNo(),
                batch.getManufacturedOn(),
                batch.getExpiresOn(),
                batch.getStatus(),
                batch.getVersion());
    }
}
