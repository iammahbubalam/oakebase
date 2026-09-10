package com.oakebase.inventory.internal.service;

import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.inventory.api.StockLedger;
import com.oakebase.inventory.api.command.PostMovementCommand;
import com.oakebase.inventory.api.query.StockAvailabilityQuery;
import com.oakebase.inventory.api.type.AdjustmentReason;
import com.oakebase.inventory.api.type.MovementType;
import com.oakebase.inventory.api.view.StockBalanceView;
import com.oakebase.inventory.api.view.StockMovementView;
import com.oakebase.inventory.internal.domain.Batch;
import com.oakebase.inventory.internal.domain.StockBalance;
import com.oakebase.inventory.internal.domain.StockMovement;
import com.oakebase.inventory.internal.permission.InventoryPermission;
import com.oakebase.inventory.internal.persistence.BatchRepository;
import com.oakebase.inventory.internal.persistence.StockBalanceRepository;
import com.oakebase.inventory.internal.persistence.StockMovementRepository;
import com.oakebase.inventory.internal.service.command.AdjustStockCommand;
import com.oakebase.inventory.internal.service.command.TransferStockCommand;
import com.oakebase.organization.api.query.WarehouseQuery;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.oakebase.inventory.internal.error.InventoryError.BATCH_NOT_FOUND;
import static com.oakebase.inventory.internal.error.InventoryError.BATCH_REQUIRED;
import static com.oakebase.inventory.internal.error.InventoryError.PRODUCT_INACTIVE;
import static com.oakebase.inventory.internal.error.InventoryError.SAME_WAREHOUSE_TRANSFER;
import static com.oakebase.inventory.internal.error.InventoryError.WAREHOUSE_INACTIVE;
import static com.oakebase.inventory.internal.error.InventoryError.WAREHOUSE_NOT_FOUND;

/**
 * The transaction boundary for the stock ledger. One command, one method, one transaction (rule 6),
 * matching {@code WarehouseService}'s shape for the read-then-manage authorization layering.
 *
 * <p>Every balance mutation goes through {@link #lockOrCreateBalance} first — a real row lock
 * ({@code SELECT ... FOR UPDATE}), not only {@code @Version} — because the concurrency proof
 * (test 4) needs the second concurrent writer to block and observe the first one's committed
 * result, not merely fail its own commit and have to be told to retry. See
 * {@code StockBalanceRepository.findForUpdate}.
 */
@Service
@Transactional(readOnly = true)
public class InventoryService implements StockLedger, StockAvailabilityQuery {

    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final StockBalanceRepository balances;
    private final StockMovementRepository movements;
    private final BatchRepository batches;
    private final WarehouseQuery warehouses;
    private final ProductQuery products;
    private final JdbcTemplate jdbc;

    InventoryService(StockBalanceRepository balances, StockMovementRepository movements,
                     BatchRepository batches, WarehouseQuery warehouses, ProductQuery products,
                     AuthorizationService authorization, AuditLog audit, JdbcTemplate jdbc) {
        this.balances = balances;
        this.movements = movements;
        this.batches = batches;
        this.warehouses = warehouses;
        this.products = products;
        this.authorization = authorization;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    // ---------------------------------------------------------------- authorization

    /**
     * 404, not 403 (rule 16) — an out-of-scope warehouse is reported identically to one that does
     * not exist. Audits the denial, the same defect class {@code WarehouseService.requireRead} and
     * {@code SupplierService.requireReadable} already found and fixed — see their javadoc.
     */
    private void requireWarehouseReadable(UUID warehouseId) {
        if (!authorization.has(InventoryPermission.READ, ScopeRef.warehouse(warehouseId))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", warehouseId,
                    Map.of("permission", InventoryPermission.READ.code(),
                            "scopeType", "WAREHOUSE",
                            "principal", authorization.current().id().toString()));
            throw new DomainException(WAREHOUSE_NOT_FOUND,
                    "No warehouse with id " + warehouseId + " is visible to you.");
        }
    }

    private void requireWarehouseAdjustable(UUID warehouseId) {
        requireWarehouseReadable(warehouseId);
        authorization.require(InventoryPermission.ADJUST, ScopeRef.warehouse(warehouseId));
    }

    private void requireWarehouseTransferable(UUID warehouseId) {
        requireWarehouseReadable(warehouseId);
        authorization.require(InventoryPermission.TRANSFER, ScopeRef.warehouse(warehouseId));
    }

    // ---------------------------------------------------------------- commands

    @Transactional
    public StockMovementView adjust(AdjustStockCommand command) {
        UUID warehouseId = command.warehouseId();
        requireWarehouseAdjustable(warehouseId);
        requireActiveWarehouse(warehouseId);
        requireActiveProduct(command.productId());

        boolean issuing = command.quantity() != null && command.quantity().signum() < 0;
        UUID batchId = resolveBatch(command.productId(), command.batchId(), issuing);
        MovementType type = issuing ? MovementType.ADJUSTMENT_OUT : MovementType.ADJUSTMENT_IN;
        Instant occurredAt = command.occurredAt() != null ? command.occurredAt() : Instant.now();

        return applyMovement(warehouseId, command.productId(), batchId, command.quantity(),
                command.unitCost(), type, command.reasonCode(), command.reasonDetail(),
                "ADJUSTMENT", UUID.randomUUID(), occurredAt);
    }

    /**
     * Posts both halves of a transfer in one transaction (rule 6 — one command, one transaction,
     * even though it touches two balance rows). The two balance rows are locked in a fixed order —
     * by warehouse id, lowest first, regardless of which is source and which is destination — so a
     * concurrent transfer running the opposite direction on the same product cannot deadlock
     * against this one (spec §14.2).
     */
    @Transactional
    public List<StockMovementView> transfer(TransferStockCommand command) {
        UUID from = command.fromWarehouseId();
        UUID to = command.toWarehouseId();
        if (from.equals(to)) {
            throw new DomainException(SAME_WAREHOUSE_TRANSFER,
                    "source and destination warehouse must differ; both were " + from);
        }
        if (command.quantity() == null || command.quantity().signum() <= 0) {
            throw new IllegalArgumentException("transfer quantity must be positive");
        }
        requireWarehouseTransferable(from);
        requireWarehouseTransferable(to);
        requireActiveWarehouse(from);
        requireActiveWarehouse(to);
        requireActiveProduct(command.productId());

        UUID batchId = resolveBatch(command.productId(), command.batchId(), true);
        Instant occurredAt = command.occurredAt() != null ? command.occurredAt() : Instant.now();
        UUID sourceDocId = UUID.randomUUID();
        BigDecimal quantity = command.quantity();

        boolean fromFirst = from.compareTo(to) <= 0;
        UUID firstWarehouse = fromFirst ? from : to;
        UUID secondWarehouse = fromFirst ? to : from;
        StockBalance first = lockOrCreateBalance(firstWarehouse, command.productId(), batchId);
        StockBalance second = lockOrCreateBalance(secondWarehouse, command.productId(), batchId);
        StockBalance sourceBalance = fromFirst ? first : second;
        StockBalance destBalance = fromFirst ? second : first;

        sourceBalance.issue(quantity.negate(), warehouses.allowsNegativeStock(from));
        BigDecimal transferCost = sourceBalance.getAvgUnitCost();
        destBalance.receive(quantity, transferCost);

        StockMovement outMovement = StockMovement.post(from, command.productId(), batchId,
                quantity.negate(), transferCost, MovementType.TRANSFER_OUT, null, null,
                "TRANSFER", sourceDocId, occurredAt);
        StockMovement inMovement = StockMovement.post(to, command.productId(), batchId,
                quantity, transferCost, MovementType.TRANSFER_IN, null, null,
                "TRANSFER", sourceDocId, occurredAt);

        movements.save(outMovement);
        movements.save(inMovement);
        balances.save(sourceBalance);
        balances.save(destBalance);
        movements.flush();

        return List.of(toMovementView(outMovement), toMovementView(inMovement));
    }

    /**
     * {@inheritDoc}
     *
     * <p>No authorization check — see the interface javadoc. Still resolves and validates the
     * batch, because that invariant belongs to this module regardless of caller.
     */
    @Override
    @Transactional
    public StockMovementView post(PostMovementCommand command) {
        MovementType type = command.movementType();
        if (type != MovementType.RECEIPT && type != MovementType.ISSUE) {
            throw new IllegalArgumentException(
                    "StockLedger.post accepts only RECEIPT or ISSUE, was " + type);
        }
        boolean issuing = type == MovementType.ISSUE;
        UUID batchId = resolveBatch(command.productId(), command.batchId(), issuing);
        Instant occurredAt = command.occurredAt() != null ? command.occurredAt() : Instant.now();

        return applyMovement(command.warehouseId(), command.productId(), batchId,
                command.quantity(), command.unitCost(), type, null, null,
                command.sourceDocType(), command.sourceDocId(), occurredAt);
    }

    /**
     * Shared by every command above: lock (or create) the one balance row a movement changes,
     * apply the movement to it, persist both rows in this transaction, and flush so the two
     * database-generated columns ({@code total_cost}, {@code total_value}) are populated on the
     * objects this method hands back.
     */
    private StockMovementView applyMovement(UUID warehouseId, UUID productId, UUID batchId,
                                            BigDecimal quantity, BigDecimal callerUnitCost,
                                            MovementType type, AdjustmentReason reasonCode,
                                            String reasonDetail, String sourceDocType,
                                            UUID sourceDocId, Instant occurredAt) {
        StockBalance balance = lockOrCreateBalance(warehouseId, productId, batchId);

        BigDecimal effectiveUnitCost;
        if (type.isReceiving()) {
            effectiveUnitCost = Objects.requireNonNull(callerUnitCost,
                    "unitCost is required for a receiving movement");
            balance.receive(quantity, effectiveUnitCost);
        } else {
            // Issues are valued at the current moving average (spec §8.5) — never at whatever the
            // caller supplied, which for an issue has no correct value to be in the first place.
            effectiveUnitCost = balance.getAvgUnitCost();
            balance.issue(quantity, warehouses.allowsNegativeStock(warehouseId));
        }

        StockMovement movement = StockMovement.post(warehouseId, productId, batchId, quantity,
                effectiveUnitCost, type, reasonCode, reasonDetail, sourceDocType, sourceDocId,
                occurredAt);

        movements.save(movement);
        balances.save(balance);
        movements.flush();

        return toMovementView(movement);
    }

    /**
     * Locks the one row a movement is about to change, creating it first if this is the very
     * first movement ever posted for this (warehouse, product, batch) triple. Two transactions
     * racing to create the same brand-new row is the one case a row lock cannot prevent — nothing
     * exists yet to lock — so the loser's {@code INSERT} is caught and retried as a lock on the
     * winner's row instead of surfacing as an opaque constraint violation.
     */
    private StockBalance lockOrCreateBalance(UUID warehouseId, UUID productId, UUID batchId) {
        Optional<StockBalance> existing = balances.findForUpdate(warehouseId, productId, batchId);
        if (existing.isPresent()) {
            return existing.get();
        }
        try {
            return balances.saveAndFlush(StockBalance.zero(warehouseId, productId, batchId));
        } catch (DataIntegrityViolationException raced) {
            return balances.findForUpdate(warehouseId, productId, batchId).orElseThrow(() -> raced);
        }
    }

    /**
     * @param issuing whether this resolution is for the issuing side of a movement — an
     *                {@code EXPIRED}/{@code BLOCKED} batch refuses only that direction; a receiving
     *                movement may still top up a batch under a manual hold.
     */
    private UUID resolveBatch(UUID productId, UUID requestedBatchId, boolean issuing) {
        if (!products.isBatchTracked(productId)) {
            return StockBalance.NIL_BATCH;
        }
        if (requestedBatchId == null) {
            throw new DomainException(BATCH_REQUIRED,
                    "product " + productId + " is batch-tracked; a batch is required");
        }
        Batch batch = batches.findById(requestedBatchId)
                .filter(b -> b.getProductId().equals(productId))
                .orElseThrow(() -> DomainException.notFound(BATCH_NOT_FOUND, "batch", requestedBatchId));
        if (issuing) {
            batch.requireIssuable();
        }
        return requestedBatchId;
    }

    // ---------------------------------------------------------------- queries

    @Transactional(readOnly = true)
    public List<StockBalanceView> balancesFor(UUID warehouseId, UUID productId, UUID batchId) {
        requireWarehouseReadable(warehouseId);
        if (batchId != null) {
            return balances.findByWarehouseIdAndProductIdAndBatchId(warehouseId, productId, batchId)
                    .map(InventoryService::toBalanceView)
                    .map(List::of)
                    .orElseGet(List::of);
        }
        return balances.findByWarehouseIdAndProductId(warehouseId, productId).stream()
                .map(InventoryService::toBalanceView)
                .toList();
    }

    /**
     * The ledger itself, keyset-paginated on {@code id} — UUIDv7 is time-ordered, so this is
     * chronological without a second sort column, the same choice {@code AuditLogQuery} already
     * made for its own append-only table. {@code from}/{@code to} still filter on
     * {@code occurred_at}, the business timestamp callers actually mean by "this month" or
     * "today" — only the page-to-page cursor rides on {@code id}.
     */
    @Transactional(readOnly = true)
    public MovementPage movements(UUID warehouseId, UUID productId, AdjustmentReason reasonCode,
                                  Instant from, Instant to, UUID cursor, int limit) {
        requireWarehouseReadable(warehouseId);
        int capped = Math.clamp(limit, 1, 200);
        String reasonCodeParam = reasonCode == null ? null : reasonCode.name();

        List<StockMovementView> fetched = jdbc.query(MOVEMENTS_PAGE_SQL, MOVEMENT_ROW_MAPPER,
                warehouseId, productId, productId, reasonCodeParam, reasonCodeParam,
                toTimestamp(from), toTimestamp(from), toTimestamp(to), toTimestamp(to),
                cursor, cursor, capped + 1);

        if (fetched.size() > capped) {
            List<StockMovementView> page = fetched.subList(0, capped);
            return new MovementPage(page, page.get(page.size() - 1).id());
        }
        return new MovementPage(fetched, null);
    }

    public record MovementPage(List<StockMovementView> entries, UUID nextCursor) {
    }

    @Override
    public BigDecimal onHand(UUID warehouseId, UUID productId, UUID batchId) {
        UUID resolved = batchId == null ? StockBalance.NIL_BATCH : batchId;
        return balances.findByWarehouseIdAndProductIdAndBatchId(warehouseId, productId, resolved)
                .map(StockBalance::getQuantityOnHand)
                .orElse(BigDecimal.ZERO);
    }

    @Override
    public BigDecimal available(UUID warehouseId, UUID productId, UUID batchId) {
        // Reservations do not exist yet — see StockAvailabilityQuery's class javadoc.
        return onHand(warehouseId, productId, batchId);
    }

    // ---------------------------------------------------------------- helpers

    private void requireActiveWarehouse(UUID warehouseId) {
        if (!warehouses.existsAndActive(warehouseId)) {
            throw DomainException.conflict(WAREHOUSE_INACTIVE,
                    "warehouse " + warehouseId + " does not exist or is archived",
                    Map.of("warehouseId", warehouseId.toString()));
        }
    }

    private void requireActiveProduct(UUID productId) {
        if (!products.existsAndActive(productId)) {
            throw DomainException.conflict(PRODUCT_INACTIVE,
                    "product " + productId + " does not exist or is archived",
                    Map.of("productId", productId.toString()));
        }
    }

    private static StockMovementView toMovementView(StockMovement movement) {
        UUID batchId = StockBalance.NIL_BATCH.equals(movement.getBatchId()) ? null : movement.getBatchId();
        return new StockMovementView(
                movement.getId(),
                movement.getWarehouseId(),
                movement.getProductId(),
                batchId,
                movement.getQuantity(),
                movement.getUnitCost(),
                movement.getTotalCost(),
                movement.getMovementType(),
                movement.getReasonCode(),
                movement.getReasonDetail(),
                movement.getSourceDocType(),
                movement.getSourceDocId(),
                movement.getOccurredAt(),
                movement.getCreatedAt());
    }

    private static StockBalanceView toBalanceView(StockBalance balance) {
        UUID batchId = StockBalance.NIL_BATCH.equals(balance.getBatchId()) ? null : balance.getBatchId();
        return new StockBalanceView(
                balance.getWarehouseId(),
                balance.getProductId(),
                batchId,
                balance.getQuantityOnHand(),
                balance.getQuantityReserved(),
                balance.getAvgUnitCost(),
                balance.getTotalValue(),
                balance.getVersion());
    }

    private static Timestamp toTimestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    // Every predicate is `(? IS NULL OR column = ?)`, the same shape AuditLogQuery.PAGE_SQL uses,
    // for the same reason: one statement serves every combination of filters.
    private static final String MOVEMENTS_PAGE_SQL = """
            SELECT id, warehouse_id, product_id, batch_id, quantity, unit_cost, total_cost,
                   movement_type, reason_code, reason_detail, source_doc_type, source_doc_id,
                   occurred_at, created_at
            FROM inventory.stock_movement
            WHERE warehouse_id = ?
              AND (CAST(? AS uuid) IS NULL OR product_id = CAST(? AS uuid))
              AND (CAST(? AS varchar) IS NULL OR reason_code = CAST(? AS varchar))
              AND (CAST(? AS timestamptz) IS NULL OR occurred_at >= CAST(? AS timestamptz))
              AND (CAST(? AS timestamptz) IS NULL OR occurred_at <= CAST(? AS timestamptz))
              AND (CAST(? AS uuid) IS NULL OR id < CAST(? AS uuid))
            ORDER BY id DESC
            LIMIT ?
            """;

    private static final RowMapper<StockMovementView> MOVEMENT_ROW_MAPPER = InventoryService::mapMovementRow;

    private static StockMovementView mapMovementRow(ResultSet rs, int rowNum) throws SQLException {
        UUID rawBatch = rs.getObject("batch_id", UUID.class);
        UUID batchId = rawBatch == null || StockBalance.NIL_BATCH.equals(rawBatch) ? null : rawBatch;
        String reasonCode = rs.getString("reason_code");
        return new StockMovementView(
                rs.getObject("id", UUID.class),
                rs.getObject("warehouse_id", UUID.class),
                rs.getObject("product_id", UUID.class),
                batchId,
                rs.getBigDecimal("quantity"),
                rs.getBigDecimal("unit_cost"),
                rs.getBigDecimal("total_cost"),
                MovementType.valueOf(rs.getString("movement_type")),
                reasonCode == null ? null : AdjustmentReason.valueOf(reasonCode),
                rs.getString("reason_detail"),
                rs.getString("source_doc_type"),
                rs.getObject("source_doc_id", UUID.class),
                rs.getTimestamp("occurred_at").toInstant(),
                rs.getTimestamp("created_at").toInstant());
    }
}
