package com.oakebase.inventory.internal.service;

import org.jspecify.annotations.Nullable;
import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.inventory.api.command.ConsumeReservationCommand;
import com.oakebase.inventory.api.command.ReservationService;
import com.oakebase.inventory.api.command.ReserveStockCommand;
import com.oakebase.inventory.api.query.ReservationQuery;
import com.oakebase.inventory.api.type.BatchStatus;
import com.oakebase.inventory.api.type.ReservationStatus;
import com.oakebase.inventory.api.view.StockMovementView;
import com.oakebase.inventory.api.view.StockReservationView;
import com.oakebase.inventory.internal.domain.Batch;
import com.oakebase.inventory.internal.domain.Reservation;
import com.oakebase.inventory.internal.domain.StockBalance;
import com.oakebase.inventory.internal.persistence.BatchRepository;
import com.oakebase.inventory.internal.persistence.ReservationRepository;
import com.oakebase.inventory.internal.persistence.StockBalanceRepository;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.platform.api.error.DomainException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.oakebase.inventory.internal.error.InventoryError.BATCH_NOT_FOUND;
import static com.oakebase.inventory.internal.error.InventoryError.INSUFFICIENT_STOCK;
import static com.oakebase.inventory.internal.error.InventoryError.RESERVATION_ALREADY_HELD;
import static com.oakebase.inventory.internal.error.InventoryError.RESERVATION_CONCURRENTLY_MODIFIED;
import static com.oakebase.inventory.internal.error.InventoryError.RESERVATION_NOT_FOUND;

/**
 * The transaction boundary for reservations (plan 11). Separate from {@link InventoryService} —
 * same reasoning {@link BatchService} already gives for being its own class — but reuses
 * {@link InventoryService}'s warehouse/product validation and its balance-row locking rather than
 * duplicating either: both are the exact invariants {@link com.oakebase.inventory.api.command.StockLedger#post}
 * already enforces. {@link InventoryService#postReservedIssue} bypasses {@link StockBalance#issue}'s
 * reserved-floor check because it is drawing down a hold this class already accounted for; the only
 * other bypass is {@link StockBalance#issueBelowReserved} (a loss, or a receipt reversal — plan 17).
 *
 * <p>No authorization in {@link #reserve}/{@link #consume}/{@link #release} — see
 * {@link ReservationService}'s interface javadoc, same contract as {@code StockLedger.post}.
 * {@link #listForWarehouse}, the one HTTP-reachable read, does authorize — via
 * {@link InventoryService#requireWarehouseReadable}, the identical {@code INVENTORY.READ} at
 * {@code WAREHOUSE} scope check {@link InventoryService#balancesFor}/{@link InventoryService#movements}
 * already use, reused rather than duplicated.
 */
@Service
@Transactional(readOnly = true)
public class ReservationServiceImpl implements ReservationService, ReservationQuery {

    private static final Logger log = LoggerFactory.getLogger(ReservationServiceImpl.class);
    private static final int RESERVATIONS_PAGE_LIMIT_DEFAULT = 50;
    private static final int RESERVATIONS_PAGE_LIMIT_MAX = 200;

    private final ReservationRepository reservations;
    private final StockBalanceRepository balances;
    private final BatchRepository batches;
    private final ProductQuery products;
    private final OrganizationQuery organizations;
    private final InventoryService inventory;
    private final JdbcTemplate jdbc;

    ReservationServiceImpl(ReservationRepository reservations, StockBalanceRepository balances,
                           BatchRepository batches, ProductQuery products,
                           OrganizationQuery organizations, InventoryService inventory,
                           JdbcTemplate jdbc) {
        this.reservations = reservations;
        this.balances = balances;
        this.batches = batches;
        this.products = products;
        this.organizations = organizations;
        this.inventory = inventory;
        this.jdbc = jdbc;
    }

    // ---------------------------------------------------------------- commands

    /**
     * {@inheritDoc}
     *
     * <p>Locks every candidate balance row up front, in immutable {@code batch_id} order (deadlock
     * safety — {@code expires_on} is mutable master data, so locking in <em>that</em> order is
     * exactly the bug plan 11's design review found in the first draft), then walks the same
     * candidates a second time in FEFO order (earliest {@code expires_on} first, then earliest
     * {@code manufactured_on} for a product with no expiry at all — raw milk's case) to decide how
     * much to draw from each, using the freshly-locked figures rather than the unlocked read used
     * only to build the candidate list. Nothing is written unless the full quantity is covered.
     */
    @Override
    @Transactional
    public List<StockReservationView> reserve(ReserveStockCommand command) {
        UUID organizationId = inventory.requireActiveWarehouse(command.warehouseId());
        inventory.requireProductInOrganization(command.productId(), organizationId);
        // A named refusal for a replayed reserve() call, not the raw constraint-violation 500 the
        // unique index alone would give a caller — that index stays as the race backstop (two
        // concurrent replays), not the primary defence. Found by the plan 11 module-auditor pass.
        if (reservations.existsBySourceDocTypeAndSourceDocIdAndSourceDocLineIdAndStatus(
                command.sourceDocType(), command.sourceDocId(), command.sourceDocLineId(),
                ReservationStatus.ACTIVE)) {
            throw new DomainException(RESERVATION_ALREADY_HELD,
                    "an ACTIVE reservation already exists for " + command.sourceDocType() + " "
                            + command.sourceDocId() + " line " + command.sourceDocLineId());
        }

        Instant now = Instant.now();
        List<UUID> fefoOrder = resolveCandidateBatchIds(command, organizationId, now);

        // Lock (and thereby create) a balance row only for a candidate that already has one — a
        // batch nothing has ever received into contributes zero available either way, so skipping
        // it is behaviour-preserving. Found by the plan 11 module-auditor pass: locking/creating a
        // row for every ACTIVE batch of a product (even ones FEFO will never draw from) both holds
        // exclusive locks for the rest of the caller's transaction and permanently litters
        // stock_balance with zero-quantity rows for batches nobody has stock in.
        Set<UUID> existingBalanceBatchIds = Set.copyOf(balances.findBatchIdsByWarehouseIdAndProductId(
                command.warehouseId(), command.productId()));
        List<UUID> lockableOrder = fefoOrder.stream().filter(existingBalanceBatchIds::contains).toList();

        Map<UUID, StockBalance> locked = new LinkedHashMap<>();
        lockableOrder.stream().sorted().forEach(batchId -> locked.put(batchId,
                inventory.lockOrCreateBalance(command.warehouseId(), command.productId(), batchId)));

        BigDecimal remaining = command.quantity();
        List<Reservation> created = new ArrayList<>();
        for (UUID batchId : lockableOrder) {
            if (remaining.signum() <= 0) {
                break;
            }
            StockBalance balance = locked.get(batchId);
            BigDecimal available = balance.getQuantityOnHand().subtract(balance.getQuantityReserved());
            BigDecimal take = remaining.min(available).max(BigDecimal.ZERO);
            if (take.signum() <= 0) {
                continue;
            }
            balance.addReservation(take);
            created.add(Reservation.hold(command.warehouseId(), command.productId(), batchId, take,
                    command.sourceDocType(), command.sourceDocId(), command.sourceDocLineId(),
                    command.expiresAt(), now));
            remaining = remaining.subtract(take);
        }

        if (remaining.signum() > 0) {
            BigDecimal onHand = locked.values().stream()
                    .map(StockBalance::getQuantityOnHand).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal reserved = locked.values().stream()
                    .map(StockBalance::getQuantityReserved).reduce(BigDecimal.ZERO, BigDecimal::add);
            throw new DomainException(INSUFFICIENT_STOCK,
                    "requested " + command.quantity() + " but only "
                            + command.quantity().subtract(remaining) + " could be covered",
                    Map.of("onHand", onHand, "reserved", reserved,
                            "available", command.quantity().subtract(remaining),
                            "requested", command.quantity()));
        }

        balances.saveAll(locked.values());
        List<Reservation> saved = reservations.saveAll(created);
        reservations.flush();
        return saved.stream().map(ReservationServiceImpl::toView).toList();
    }

    /**
     * @param command.batchId() non-null pins one batch and skips FEFO/the shelf-life floor entirely
     *                          — the caller made an explicit choice. {@code null} triggers FEFO.
     */
    private List<UUID> resolveCandidateBatchIds(ReserveStockCommand command, UUID organizationId,
                                                Instant now) {
        if (!products.isBatchTracked(command.productId())) {
            return List.of(StockBalance.NIL_BATCH);
        }
        if (command.batchId() != null) {
            Batch batch = batches.findById(command.batchId())
                    .filter(b -> b.getProductId().equals(command.productId()))
                    .orElseThrow(() -> DomainException.notFound(BATCH_NOT_FOUND, "batch", command.batchId()));
            batch.requireIssuable();
            return List.of(command.batchId());
        }

        ZoneId zone = organizations.timezoneOf(organizationId);
        LocalDate shelfLifeFloor = command.expiresAt().atZone(zone).toLocalDate();

        return batches.findByProductIdAndStatusOrderByExpiresOnAsc(command.productId(), BatchStatus.ACTIVE)
                .stream()
                .filter(b -> b.getExpiresOn() == null || !b.getExpiresOn().isBefore(shelfLifeFloor))
                .sorted(Comparator
                        .comparing(Batch::getExpiresOn, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(Batch::getManufacturedOn, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(Batch::getId))
                .map(Batch::getId)
                .toList();
    }

    @Override
    @Transactional
    public StockMovementView consume(UUID reservationId, ConsumeReservationCommand command) {
        Reservation reservation = reservations.findById(reservationId)
                .orElseThrow(() -> DomainException.notFound(RESERVATION_NOT_FOUND, "reservation", reservationId));
        // Same invariants StockLedger.post enforces for any other issue — reserve() already checks
        // these; consume() had silently not, which meant a reservation could be fulfilled from a
        // warehouse or against a product that had been archived after the hold was taken. release()
        // deliberately does NOT get this check (see its own javadoc) — cancelling a hold never
        // needs to deliver anything, so there is nothing an archived warehouse should block there.
        // Found by the plan 11 module-auditor pass; the release() asymmetry misstated here until
        // the definition-of-done pass caught it — this comment previously (and PROGRESS's decision
        // log, wrongly) claimed release() already had this check too.
        UUID organizationId = inventory.requireActiveWarehouse(reservation.getWarehouseId());
        inventory.requireProductInOrganization(reservation.getProductId(), organizationId);
        if (!StockBalance.NIL_BATCH.equals(reservation.getBatchId())) {
            Batch batch = batches.findById(reservation.getBatchId())
                    .orElseThrow(() -> DomainException.notFound(BATCH_NOT_FOUND, "batch", reservation.getBatchId()));
            batch.requireIssuable();
        }

        BigDecimal amount = reservation.consume(command.quantity());
        Instant occurredAt = command.occurredAt() != null ? command.occurredAt() : Instant.now();

        StockMovementView view = inventory.postReservedIssue(reservation.getWarehouseId(),
                reservation.getProductId(), reservation.getBatchId(), amount,
                command.sourceDocType(), command.sourceDocId(), occurredAt);

        try {
            reservations.save(reservation);
            reservations.flush();
        } catch (ObjectOptimisticLockingFailureException e) {
            throw concurrentModification(e);
        }
        return view;
    }

    @Override
    @Transactional
    public void release(UUID reservationId) {
        Reservation reservation = reservations.findById(reservationId)
                .orElseThrow(() -> DomainException.notFound(RESERVATION_NOT_FOUND, "reservation", reservationId));
        BigDecimal amount = reservation.release();
        if (amount.signum() > 0) {
            StockBalance balance = inventory.lockOrCreateBalance(reservation.getWarehouseId(),
                    reservation.getProductId(), reservation.getBatchId());
            balance.removeReservation(amount);
            balances.save(balance);
        }
        try {
            reservations.save(reservation);
            reservations.flush();
        } catch (ObjectOptimisticLockingFailureException e) {
            throw concurrentModification(e);
        }
    }

    /**
     * {@code MANDATORY}, not the class default — module-auditor/definition-of-done-auditor, sixth
     * pass: this method exists purely to extend the CALLER's own transaction's lock coverage
     * (its whole point is locks that outlive the call and are still held when the caller's later
     * statements run). With the class-level {@code @Transactional(readOnly = true)} default, calling
     * it with no transaction already open would silently start and commit a brand-new one just for
     * this method, taking every lock and releasing all of them again before returning — succeeding
     * with no observable effect, protecting nothing. {@code MANDATORY} makes that misuse a loud
     * {@code IllegalTransactionStateException} instead of a silent no-op.
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockCandidateBalances(UUID warehouseId, UUID productId) {
        Objects.requireNonNull(warehouseId, "warehouseId");
        Objects.requireNonNull(productId, "productId");
        balances.findBatchIdsByWarehouseIdAndProductId(warehouseId, productId).stream()
                .sorted()
                .forEach(batchId -> inventory.lockOrCreateBalance(warehouseId, productId, batchId));
    }

    /**
     * Translates the version conflict from two concurrent {@code consume}/{@code release} calls on
     * one reservation into a named domain error instead of leaking
     * {@link ObjectOptimisticLockingFailureException} — an internal persistence type — to a caller
     * that has no way to classify it. Found by the plan 11 module-auditor pass: the data itself was
     * always correct (the loser's write genuinely did not apply), only the exception type was wrong.
     *
     * <p>Logged, and the original exception chained as the cause — this is a real, if expected,
     * race, and on a published contract with no HTTP layer to record it, this log line is the only
     * server-side trace it leaves. Found missing entirely by the plan 11 definition-of-done pass.
     */
    private static DomainException concurrentModification(ObjectOptimisticLockingFailureException e) {
        log.debug("reservation version conflict — a concurrent consume/release lost the race", e);
        DomainException domainException = new DomainException(RESERVATION_CONCURRENTLY_MODIFIED,
                "this reservation was changed by another request at the same moment", Map.of());
        domainException.initCause(e);
        return domainException;
    }

    // ---------------------------------------------------------------- queries (no auth — published API)

    @Override
    public List<StockReservationView> findBySourceDoc(String sourceDocType, UUID sourceDocId) {
        return reservations.findBySourceDocTypeAndSourceDocId(sourceDocType, sourceDocId).stream()
                .map(ReservationServiceImpl::toView).toList();
    }

    @Override
    public boolean existsActiveForSourceDoc(String sourceDocType, UUID sourceDocId) {
        return reservations.existsBySourceDocTypeAndSourceDocIdAndStatus(
                sourceDocType, sourceDocId, ReservationStatus.ACTIVE);
    }

    @Override
    public List<StockReservationView> findActiveByBatch(UUID batchId) {
        return reservations.findByBatchIdAndStatus(batchId, ReservationStatus.ACTIVE).stream()
                .map(ReservationServiceImpl::toView).toList();
    }

    // ---------------------------------------------------------------- HTTP-facing read (authorized)

    /**
     * {@code warehouseId} is required, not optional — the first draft made it optional, which let
     * an out-of-scope caller list the whole deployment's reservations (test 6's exact defect class,
     * caught by the design review). Keyset-paginated on {@code (created_at, id)}, both descending,
     * backed by {@code stock_reservation_warehouse_active_idx}. Defaults to {@code ACTIVE} when
     * {@code status} is omitted — the ops-visibility question this endpoint exists for.
     */
    @Transactional(readOnly = true)
    public ReservationPage listForWarehouse(UUID warehouseId, UUID productId, ReservationStatus status,
                                            Instant cursorCreatedAt, UUID cursorId, int limit) {
        inventory.requireWarehouseReadable(warehouseId);
        int capped = Math.clamp(limit <= 0 ? RESERVATIONS_PAGE_LIMIT_DEFAULT : limit,
                1, RESERVATIONS_PAGE_LIMIT_MAX);
        ReservationStatus effectiveStatus = status == null ? ReservationStatus.ACTIVE : status;
        Timestamp cursorTs = cursorCreatedAt == null ? null : Timestamp.from(cursorCreatedAt);

        List<ReservationRow> fetched = jdbc.query(RESERVATIONS_PAGE_SQL, RESERVATION_ROW_MAPPER,
                warehouseId, productId, productId, effectiveStatus.name(),
                cursorTs, cursorTs, cursorId, capped + 1);

        if (fetched.size() > capped) {
            List<ReservationRow> page = fetched.subList(0, capped);
            ReservationRow last = page.get(page.size() - 1);
            return new ReservationPage(page.stream().map(ReservationRow::view).toList(),
                    last.createdAt(), last.view().id());
        }
        return new ReservationPage(fetched.stream().map(ReservationRow::view).toList(), null, null);
    }

    /** A page of reservations. {@code nextCursorId} is {@code null} once exhausted. */
    public record ReservationPage(List<StockReservationView> entries,
                                  @Nullable Instant nextCursorCreatedAt, @Nullable UUID nextCursorId) {
    }

    private record ReservationRow(StockReservationView view, Instant createdAt) {
    }

    private static final String RESERVATIONS_PAGE_SQL = """
            SELECT id, warehouse_id, product_id, batch_id, quantity, quantity_consumed,
                   source_doc_type, source_doc_id, source_doc_line_id, status, expires_at,
                   created_at, version
            FROM inventory.stock_reservation
            WHERE warehouse_id = ?
              AND (CAST(? AS uuid) IS NULL OR product_id = CAST(? AS uuid))
              AND status = ?
              AND (CAST(? AS timestamptz) IS NULL
                   OR (created_at, id) < (CAST(? AS timestamptz), CAST(? AS uuid)))
            ORDER BY created_at DESC, id DESC
            LIMIT ?
            """;

    private static final RowMapper<ReservationRow> RESERVATION_ROW_MAPPER =
            ReservationServiceImpl::mapReservationRow;

    private static ReservationRow mapReservationRow(ResultSet rs, int rowNum) throws SQLException {
        UUID rawBatch = rs.getObject("batch_id", UUID.class);
        UUID batchId = rawBatch == null || StockBalance.NIL_BATCH.equals(rawBatch) ? null : rawBatch;
        BigDecimal quantity = rs.getBigDecimal("quantity");
        BigDecimal consumed = rs.getBigDecimal("quantity_consumed");
        StockReservationView view = new StockReservationView(
                rs.getObject("id", UUID.class),
                rs.getObject("warehouse_id", UUID.class),
                rs.getObject("product_id", UUID.class),
                batchId,
                quantity,
                consumed,
                quantity.subtract(consumed),
                rs.getString("source_doc_type"),
                rs.getObject("source_doc_id", UUID.class),
                rs.getObject("source_doc_line_id", UUID.class),
                ReservationStatus.valueOf(rs.getString("status")),
                rs.getTimestamp("expires_at").toInstant(),
                rs.getLong("version"));
        return new ReservationRow(view, rs.getTimestamp("created_at").toInstant());
    }

    // ---------------------------------------------------------------- mapping

    private static StockReservationView toView(Reservation r) {
        UUID batchId = StockBalance.NIL_BATCH.equals(r.getBatchId()) ? null : r.getBatchId();
        return new StockReservationView(
                r.getId(),
                r.getWarehouseId(),
                r.getProductId(),
                batchId,
                r.getQuantity(),
                r.getQuantityConsumed(),
                r.remaining(),
                r.getSourceDocType(),
                r.getSourceDocId(),
                r.getSourceDocLineId(),
                r.getStatus(),
                r.getExpiresAt(),
                r.getVersion());
    }
}
