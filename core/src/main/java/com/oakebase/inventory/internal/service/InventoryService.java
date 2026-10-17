package com.oakebase.inventory.internal.service;

import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.catalog.api.query.UomQuery;
import com.oakebase.catalog.api.view.UomSummary;
import com.oakebase.catalog.api.view.ProductSummary;
import com.oakebase.inventory.api.command.PostMovementCommand;
import com.oakebase.inventory.api.command.StockLedger;
import com.oakebase.inventory.api.query.StockAvailabilityQuery;
import com.oakebase.inventory.api.type.AdjustmentReason;
import com.oakebase.inventory.api.type.MovementType;
import com.oakebase.inventory.api.view.StockBalanceListView;
import com.oakebase.inventory.api.view.StockMovementListView;
import com.oakebase.inventory.api.view.StockMovementView;
import com.oakebase.inventory.internal.domain.Batch;
import com.oakebase.inventory.internal.domain.StockBalance;
import com.oakebase.inventory.internal.domain.StockMovement;
import com.oakebase.inventory.internal.permission.InventoryPermission;
import com.oakebase.inventory.internal.persistence.BatchRepository;
import com.oakebase.inventory.internal.persistence.LocationSettingRepository;
import com.oakebase.inventory.internal.persistence.StockBalanceRepository;
import com.oakebase.inventory.internal.persistence.StockMovementRepository;
import com.oakebase.inventory.internal.service.command.AdjustStockCommand;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.organization.api.query.LocationQuery;
import com.oakebase.organization.api.type.LocationCapability;
import com.oakebase.organization.api.view.LocationRef;
import com.oakebase.organization.api.view.LocationView;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.time.BusinessDates;
import com.oakebase.platform.api.web.Cursor;
import com.oakebase.platform.api.web.CursorPage;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.oakebase.inventory.internal.error.InventoryError.ADJUSTMENT_REASON_INVALID_FOR_DIRECTION;
import static com.oakebase.inventory.internal.error.InventoryError.BATCH_NOT_FOUND;
import static com.oakebase.inventory.internal.error.InventoryError.BATCH_REQUIRED;
import static com.oakebase.inventory.internal.error.InventoryError.MOVEMENT_INVALID_TYPE_FOR_ENDPOINT;
import static com.oakebase.inventory.internal.error.InventoryError.PRODUCT_INACTIVE;
import static com.oakebase.inventory.internal.error.InventoryError.LOCATION_CANNOT_HOLD_STOCK;
import static com.oakebase.inventory.internal.error.InventoryError.LOCATION_INACTIVE;
import static com.oakebase.inventory.internal.error.InventoryError.LOCATION_NOT_FOUND;

/**
 * The transaction boundary for the stock ledger. One command, one method, one transaction (rule 6),
 * matching {@code LocationService}'s shape for the read-then-manage authorization layering.
 *
 * <p>Every balance mutation goes through {@link #lockOrCreateBalance} first — a real row lock
 * ({@code SELECT ... FOR UPDATE}), not only {@code @Version} — because the concurrency proof
 * (test 4) needs the second concurrent writer to block and observe the first one's committed
 * result, not merely fail its own commit. The brand-new-row case is handled by an
 * {@code INSERT ... ON CONFLICT DO NOTHING} before the lock, so two transactions racing to post
 * the first-ever movement for one triple both succeed.
 *
 * <p>{@link #adjust} and {@link #transfer} run their work through {@link IdempotencyGuard} (rule
 * 13): the ledger is append-only, so a retried post can only be undone by a reversing entry, not
 * a delete — the guard makes a client's retry after a timeout return the first result and write
 * nothing. The key is scoped to the caller. {@link #post} is not guarded here: it is a
 * module-to-module contract, and the calling module owns {@code Idempotency-Key} at its own
 * endpoint.
 */
@Service
@Transactional(readOnly = true)
public class InventoryService implements StockLedger, StockAvailabilityQuery {

    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final IdempotencyGuard idempotency;
    private final StockBalanceRepository balances;
    private final StockMovementRepository movements;
    private final BatchRepository batches;
    private final LocationQuery locations;
    private final LocationSettingRepository settings;
    private final OrganizationQuery organizations;
    private final ProductQuery products;
    private final UomQuery uoms;
    private final JdbcTemplate jdbc;
    private final StockJournal stockJournal;
    private final BusinessDates businessDates;

    InventoryService(StockBalanceRepository balances, StockMovementRepository movements,
                     BatchRepository batches, LocationQuery locations, LocationSettingRepository settings,
                     OrganizationQuery organizations, ProductQuery products, UomQuery uoms,
                     AuthorizationService authorization, AuditLog audit,
                     IdempotencyGuard idempotency, JdbcTemplate jdbc, StockJournal stockJournal,
                     BusinessDates businessDates) {
        this.stockJournal = stockJournal;
        this.businessDates = businessDates;
        this.balances = balances;
        this.movements = movements;
        this.batches = batches;
        this.locations = locations;
        this.settings = settings;
        this.organizations = organizations;
        this.products = products;
        this.uoms = uoms;
        this.authorization = authorization;
        this.audit = audit;
        this.idempotency = idempotency;
        this.jdbc = jdbc;
    }

    // ---------------------------------------------------------------- authorization

    /**
     * 404, not 403 (rule 16) — a location the caller may not read is reported identically to one
     * that does not exist. It is checked at the location's own scope, so a grant at the location, at an
     * org unit that operates it or at the organization covers it. Audits a denial, the same defect class
     * {@code LocationService.requireRead} already found and fixed — see its javadoc.
     * Package-visible for {@code ReservationServiceImpl.listForLocation}, the same shape as
     * {@link #balancesFor}/{@link #movements}.
     */
    LocationView requireLocationReadable(UUID locationId) {
        LocationView point = locations.findById(locationId)
                .orElseThrow(() -> locationNotVisible(locationId));
        if (!authorization.has(InventoryPermission.READ, InventoryLocations.scopeOf(point))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", locationId,
                    Map.of("permission", InventoryPermission.READ.code(),
                            "scopeType", "LOCATION",
                            "principal", authorization.current().id().toString()));
            throw locationNotVisible(locationId);
        }
        return point;
    }

    /** The label a list page carries for its one location - taken from the view the access check already loaded. */
    static LocationRef locationRef(LocationView location) {
        return new LocationRef(location.id(), location.code(), location.name());
    }

    private static DomainException locationNotVisible(UUID locationId) {
        return new DomainException(LOCATION_NOT_FOUND,
                "No location with id " + locationId + " is visible to you.");
    }

    private LocationView requireLocationAdjustable(UUID locationId) {
        LocationView point = requireLocationReadable(locationId);
        authorization.require(InventoryPermission.ADJUST, InventoryLocations.scopeOf(point));
        return requireUsable(point);
    }

    private String scopedKey(String idempotencyKey) {
        return authorization.current().id() + ":" + idempotencyKey;
    }

    // ---------------------------------------------------------------- commands

    @Transactional
    public IdempotentResult<StockMovementView> adjust(String idempotencyKey, AdjustStockCommand command) {
        return idempotency.execute("inventory.adjust", scopedKey(idempotencyKey), command,
                201, StockMovementView.class, () -> doAdjust(command));
    }

    private StockMovementView doAdjust(AdjustStockCommand command) {
        if (command.reasonCode() == AdjustmentReason.TRANSIT_LOSS) {
            // Written only by receiving a transfer short, citing the transfer; as an adjustment it would be booked as a
            // loss in transit for a transfer that does not exist.
            throw new DomainException(ADJUSTMENT_REASON_INVALID_FOR_DIRECTION,
                    "TRANSIT_LOSS is recorded by receiving a transfer short, not by an adjustment");
        }
        LocationView point = requireLocationAdjustable(command.locationId());
        requireProductInOrganization(command.productId(), point.organizationId());

        boolean issuing = command.quantity() != null && command.quantity().signum() < 0;
        if (!issuing) {
            requireCanHold(point);
        }
        // An adjustment out records a loss already found on the shelf — an EXPIRED or BLOCKED batch
        // is exactly where most of those happen, so the batch's "may not issue" status does not
        // apply here (owner, 2026-09-26; plan 17 fix round). Sales and transfers keep it.
        UUID batchId = resolveBatch(command.productId(), command.batchId(), false);
        MovementType type = issuing ? MovementType.ADJUSTMENT_OUT : MovementType.ADJUSTMENT_IN;
        Instant occurredAt = command.occurredAt() != null ? command.occurredAt() : Instant.now();

        return applyMovement(null, point, command.productId(), batchId, command.quantity(),
                command.unitCost(), type, command.reasonCode(), command.reasonDetail(),
                "ADJUSTMENT", UUID.randomUUID(), occurredAt, issuing);
    }

    /**
     * Moves stock between two locations as a {@code TRANSFER_OUT} / {@code TRANSFER_IN} pair, at the
     * sender's moving-average cost (spec §8.5), in the caller's transaction. Package-visible: the
     * {@code StockTransfer} service is the only caller, and it owns every validation about who may
     * move what from where. The two balance rows are locked in a fixed order — by location id,
     * lowest first, regardless of which is the sender — so a transfer running the opposite direction
     * on the same product cannot deadlock against this one (spec §14.2).
     */
    MovementPair postTransferPair(LocationView from, LocationView to, UUID productId, UUID batchId,
                                        BigDecimal quantity, UUID sourceDocId, Instant occurredAt) {
        businessDates.requireAcceptable(occurredAt, false);
        if (quantity == null || quantity.signum() <= 0) {
            throw new IllegalArgumentException("transfer quantity must be positive");
        }
        holdInUse(to);
        UUID actor = authorization.current().id();

        boolean fromFirst = from.id().compareTo(to.id()) <= 0;
        StockBalance first = lockOrCreateBalance(fromFirst ? from.id() : to.id(), productId, batchId);
        StockBalance second = lockOrCreateBalance(fromFirst ? to.id() : from.id(), productId, batchId);
        StockBalance sourceBalance = fromFirst ? first : second;
        StockBalance destBalance = fromFirst ? second : first;

        BigDecimal transferCost = sourceBalance.getAvgUnitCost();
        StockMovement outMovement = StockMovement.post(from.id(), from.effectiveOrgUnitId(), productId, batchId,
                quantity.negate(), transferCost, MovementType.TRANSFER_OUT, null, null,
                "TRANSFER", sourceDocId, occurredAt, actor);
        StockMovement inMovement = StockMovement.post(to.id(), to.effectiveOrgUnitId(), productId, batchId,
                quantity, transferCost, MovementType.TRANSFER_IN, null, null,
                "TRANSFER", sourceDocId, occurredAt, actor);

        sourceBalance.issue(quantity.negate(), allowsNegativeStock(from.id()));
        destBalance.receive(quantity, transferCost);

        movements.save(outMovement);
        movements.save(inMovement);
        balances.save(sourceBalance);
        balances.save(destBalance);
        movements.flush();

        return new MovementPair(toMovementView(outMovement), toMovementView(inMovement));
    }

    /** The two halves of one transfer leg, named so nobody has to remember that index 0 is the outbound one. */
    record MovementPair(StockMovementView out, StockMovementView in) {
    }

    /**
     * Writes off stock that was dispatched but never arrived, from the in-transit location, citing the transfer. Written
     * in the caller's lock order, one line at a time; the books are posted once for the whole receipt by
     * {@link #postTransitLossEntry}. Package-visible for the same reason as {@link #postTransferPair}.
     */
    StockMovement writeTransitLoss(LocationView transit, UUID productId, UUID batchId, BigDecimal quantity,
                                   UUID transferId, Instant occurredAt) {
        return writeMovement(null, transit, productId, batchId, quantity.negate(), BigDecimal.ZERO,
                MovementType.ADJUSTMENT_OUT, AdjustmentReason.TRANSIT_LOSS, null, "TRANSFER", transferId, occurredAt, true);
    }

    /** One item of a stock count to lock: the balance row a count line will change. */
    record CountItem(UUID productId, UUID batchId) {
    }

    /** One variance of a stock count, ready to be written as an adjustment. */
    record CountVariance(UUID productId, UUID batchId, BigDecimal variance, BigDecimal gainUnitCost,
                         AdjustmentReason reason) {
    }

    /**
     * Locks the balance rows of a count's items - <strong>in {@code (productId, batchId)} order</strong>, the order every
     * stock-touching command takes them - and returns each one's current moving-average cost. The caller computes the
     * book quantity only after this, so a movement that commits meanwhile cannot slip between the two.
     */
    Map<CountItem, BigDecimal> lockForCount(UUID locationId, List<CountItem> items) {
        Map<CountItem, BigDecimal> averageCosts = new java.util.LinkedHashMap<>();
        items.stream().sorted(Comparator.comparing(CountItem::productId).thenComparing(CountItem::batchId))
                .forEach(item -> averageCosts.put(item,
                        lockOrCreateBalance(locationId, item.productId(), item.batchId()).getAvgUnitCost()));
        return averageCosts;
    }

    /**
     * Writes the variances of a stock count as ordinary adjustments - the same write path as any adjustment, so
     * the date rule, the negative-stock policy and the archive hold all apply - and posts <strong>one</strong> journal entry
     * for the whole count. A gain asks whether the location may hold stock; a loss may take stock below what is set aside,
     * like any adjustment out. Written in the order given (the caller sorts), dated when the shelf was counted.
     *
     * @param orgUnitStamp the org unit the count was stamped with when it was opened (rule 19)
     * @return the movements written, one per non-zero variance
     */
    List<StockMovement> postCountMovements(LocationView point, List<CountVariance> variances, UUID countId, Instant countedAt,
                                           @Nullable UUID orgUnitStamp) {
        if (variances.stream().anyMatch(v -> v.variance().signum() > 0)) {
            requireCanHold(point);
        }
        List<StockMovement> written = new ArrayList<>();
        for (CountVariance variance : variances) {
            if (variance.variance().signum() == 0) {
                continue;
            }
            boolean gain = variance.variance().signum() > 0;
            written.add(writeMovement(orgUnitStamp, point, variance.productId(), variance.batchId(), variance.variance(),
                    gain ? variance.gainUnitCost() : BigDecimal.ZERO,
                    gain ? MovementType.ADJUSTMENT_IN : MovementType.ADJUSTMENT_OUT,
                    variance.reason() == null ? AdjustmentReason.RECOUNT : variance.reason(), null,
                    "STOCK_COUNT", countId, countedAt, true));
        }
        if (written.isEmpty()) {
            // A count where every line came out exact writes nothing - but it is still dated, and a closed period refuses it.
            stockJournal.requireOpenPeriod(point.organizationId(), countedAt);
        }
        stockJournal.post(written, point, orgUnitStamp);
        return written;
    }

    /**
     * Posts <strong>one</strong> journal entry for all the shortages of a receipt. The loss is charged to
     * {@code chargeTo} - the location that counted the shortage - because the movements sit at the system transit
     * location, which the books refuse as a place.
     */
    void postTransitLossEntry(List<StockMovement> losses, LocationView chargeTo) {
        stockJournal.post(losses, chargeTo);
    }

    /**
     * {@inheritDoc}
     *
     * <p>No authorization or idempotency here — see the interface javadoc. Still resolves and
     * validates the batch and the product's organization, because those invariants belong to this
     * module regardless of caller.
     */
    @Override
    @Transactional
    public StockMovementView post(PostMovementCommand command) {
        MovementType type = command.movementType();
        if (type != MovementType.RECEIPT && type != MovementType.ISSUE) {
            throw new DomainException(MOVEMENT_INVALID_TYPE_FOR_ENDPOINT,
                    "StockLedger.post accepts only RECEIPT or ISSUE, was " + type);
        }
        LocationView point = requireActiveLocation(command.locationId());
        requireProductInOrganization(command.productId(), point.organizationId());
        if (!issuing(type)) {
            requireCanHold(point);
        }

        boolean issuing = type == MovementType.ISSUE;
        UUID batchId = resolveBatch(command.productId(), command.batchId(), issuing);
        Instant occurredAt = command.occurredAt() != null ? command.occurredAt() : Instant.now();

        return applyMovement(command.orgUnitId(), point, command.productId(), batchId,
                command.quantity(), command.unitCost(), type, null, null,
                command.sourceDocType(), command.sourceDocId(), occurredAt, false);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Same validation as {@link #post} except the one question that is about <em>new</em> stock: whether the location
     * may hold stock. This puts back stock that left this same location, and switching {@code HOLD_STOCK} off never
     * strands what was already taken (rule 18, core plan 26).
     */
    @Override
    @Transactional
    public StockMovementView returnToStock(PostMovementCommand command) {
        if (command.movementType() != MovementType.RECEIPT) {
            throw new DomainException(MOVEMENT_INVALID_TYPE_FOR_ENDPOINT,
                    "StockLedger.returnToStock accepts only RECEIPT, was " + command.movementType());
        }
        LocationView point = requireActiveLocation(command.locationId());
        requireProductInOrganization(command.productId(), point.organizationId());
        UUID batchId = resolveBatch(command.productId(), command.batchId(), false);
        Instant occurredAt = command.occurredAt() != null ? command.occurredAt() : Instant.now();
        return applyMovement(command.orgUnitId(), point, command.productId(), batchId,
                command.quantity(), command.unitCost(), MovementType.RECEIPT, null, null,
                command.sourceDocType(), command.sourceDocId(), occurredAt, false);
    }

    @Override
    @Transactional
    public StockMovementView reverseReceipt(PostMovementCommand command) {
        if (command.movementType() != MovementType.ISSUE) {
            throw new DomainException(MOVEMENT_INVALID_TYPE_FOR_ENDPOINT,
                    "StockLedger.reverseReceipt accepts only ISSUE, was " + command.movementType());
        }
        LocationView point = requireActiveLocation(command.locationId());
        requireProductInOrganization(command.productId(), point.organizationId());

        UUID batchId = resolveBatch(command.productId(), command.batchId(), false);
        Instant occurredAt = command.occurredAt() != null ? command.occurredAt() : Instant.now();

        return applyMovement(command.orgUnitId(), point, command.productId(), batchId,
                command.quantity(), command.unitCost(), MovementType.ISSUE, null, null,
                command.sourceDocType(), command.sourceDocId(), occurredAt, true);
    }

    /**
     * Writes one movement (see {@link #writeMovement}) and, if it is one {@code inventory} owns, posts it to the general
     * ledger in the same transaction ({@link StockJournal}, core plan 26). Every adjustment passes through here, so a new
     * caller cannot forget the books.
     */
    private StockMovementView applyMovement(@Nullable UUID orgUnitStamp, LocationView point, UUID productId, UUID batchId,
                                            BigDecimal quantity, BigDecimal callerUnitCost,
                                            MovementType type, AdjustmentReason reasonCode,
                                            String reasonDetail, String sourceDocType,
                                            UUID sourceDocId, Instant occurredAt,
                                            boolean ignoreReservedFloor) {
        StockMovement movement = writeMovement(orgUnitStamp, point, productId, batchId, quantity, callerUnitCost, type, reasonCode, reasonDetail, sourceDocType, sourceDocId, occurredAt, ignoreReservedFloor);
        stockJournal.post(List.of(movement), point);
        return toMovementView(movement);
    }

    /**
     * The ledger half, shared by every command above: lock (or create) the one balance row a movement changes, build the
     * movement so its own invariants (sign matches type, quantity non-zero, reason direction) run <em>before</em> the
     * balance is touched, apply it, persist both rows in this transaction, and flush so the database-generated columns are
     * populated on the object handed back. Posts nothing to the books.
     */
    private StockMovement writeMovement(@Nullable UUID orgUnitStamp, LocationView point, UUID productId, UUID batchId,
                                            BigDecimal quantity, BigDecimal callerUnitCost,
                                            MovementType type, AdjustmentReason reasonCode,
                                            String reasonDetail, String sourceDocType,
                                            UUID sourceDocId, Instant occurredAt,
                                            boolean ignoreReservedFloor) {
        // First: before any lock or write (core plan 27). An opening balance describes the past by nature.
        businessDates.requireAcceptable(occurredAt, reasonCode == AdjustmentReason.OPENING_BALANCE);
        if (type.isReceiving()) {
            // Stock arriving makes the location "in use": hold it so a concurrent archive either waits for this
            // and then sees the stock, or wins and this is refused (core plan 25). Whether it may hold stock at
            // all is decided by the caller where the arrival is decided (post, adjust, transfer open/dispatch) -
            // not here, so stock already on its way back (a reversal, a dispatched transfer) is never stranded.
            holdInUse(point);
        }
        StockBalance balance = lockOrCreateBalance(point.id(), productId, batchId);

        // Issues are valued at the current moving average (spec §8.5) — never at whatever the
        // caller supplied, which for an issue has no correct value in the first place.
        BigDecimal effectiveUnitCost = type.isReceiving() ? callerUnitCost : balance.getAvgUnitCost();

        StockMovement movement = StockMovement.post(point.id(),
                orgUnitStamp != null ? orgUnitStamp : point.effectiveOrgUnitId(), productId, batchId, quantity,
                effectiveUnitCost, type, reasonCode, reasonDetail, sourceDocType, sourceDocId,
                occurredAt, authorization.current().id());

        if (type.isReceiving()) {
            balance.receive(quantity, effectiveUnitCost);
        } else if (ignoreReservedFloor) {
            balance.issueBelowReserved(quantity, allowsNegativeStock(point.id()));
        } else {
            balance.issue(quantity, allowsNegativeStock(point.id()));
        }

        movements.save(movement);
        balances.save(balance);
        movements.flush();

        return movement;
    }

    /**
     * Posts the ISSUE side of a reservation draw-down. Package-visible — called only by
     * {@code ReservationServiceImpl.consume}, never through {@link StockLedger#post}: this is
     * deliberately <strong>not</strong> the public contract, because it must bypass the
     * unreserved-issue reserved-floor check {@link StockBalance#issue} enforces — {@code quantity}
     * here was already set aside for exactly this by an earlier {@code reserve()}. The location's
     * negative-stock policy still applies (plan 17: a loss can leave on-hand below the hold).
     * Valued at the current moving average, the same rule every other issue follows.
     */
    StockMovementView postReservedIssue(LocationView point, UUID productId, UUID batchId,
                                        BigDecimal quantity, String sourceDocType, UUID sourceDocId,
                                        Instant occurredAt) {
        StockBalance balance = lockOrCreateBalance(point.id(), productId, batchId);
        BigDecimal effectiveUnitCost = balance.getAvgUnitCost();

        StockMovement movement = StockMovement.post(point.id(), point.effectiveOrgUnitId(), productId, batchId,
                quantity.negate(), effectiveUnitCost, MovementType.ISSUE, null, null,
                sourceDocType, sourceDocId, occurredAt, authorization.current().id());

        balance.consumeReservation(quantity, allowsNegativeStock(point.id()));

        movements.save(movement);
        balances.save(balance);
        movements.flush();

        return toMovementView(movement);
    }

    /**
     * Locks the one row a movement is about to change, creating a zero row first if this is the
     * very first movement ever posted for this (location, product, batch) triple. The create is
     * {@code INSERT ... ON CONFLICT DO NOTHING} — so two transactions racing to post the first-ever
     * movement for one triple both proceed: one inserts, the other's insert is a no-op, and both
     * then lock the same row and serialise on it. Package-visible for
     * {@code ReservationServiceImpl}'s FEFO candidate locking — see
     * {@link #requireActiveLocation}'s javadoc on why these are shared rather than duplicated.
     */
    StockBalance lockOrCreateBalance(UUID locationId, UUID productId, UUID batchId) {
        balances.insertIfAbsent(locationId, productId, batchId);
        return balances.findForUpdate(locationId, productId, batchId)
                .orElseThrow(() -> new IllegalStateException(
                        "balance row vanished between insert and lock: "
                                + locationId + "/" + productId + "/" + batchId));
    }

    /**
     * @param issuing whether this resolution is for the issuing side of a movement — an
     *                {@code EXPIRED}/{@code BLOCKED} batch refuses only that direction; a receiving
     *                movement may still top up a batch under a manual hold.
     */
    UUID resolveBatch(UUID productId, UUID requestedBatchId, boolean issuing) {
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
    public CursorPage<StockBalanceListView> balancesFor(UUID locationId, UUID productId, UUID batchId,
                                                        boolean includeEmpty, String cursor, int limit) {
        LocationRef place = locationRef(requireLocationReadable(locationId));
        int size = Cursor.limit(limit);
        List<String> after = Cursor.decode(cursor, "stock-balances", 2);

        StringBuilder sql = new StringBuilder("""
                SELECT location_id, product_id, batch_id, quantity_on_hand, quantity_reserved, avg_unit_cost,
                       total_value, version
                FROM inventory.stock_balance WHERE location_id = ?""");
        List<Object> args = new ArrayList<>(List.of(locationId));
        if (productId != null) {
            sql.append(" AND product_id = ?");
            args.add(productId);
        }
        if (batchId != null) {
            sql.append(" AND batch_id = ?");
            args.add(batchId);
        }
        if (!includeEmpty) {
            // A row stays after it empties (the ledger never deletes); nobody asks to see those.
            sql.append(" AND (quantity_on_hand <> 0 OR quantity_reserved <> 0)");
        }
        if (after != null) {
            sql.append(" AND (product_id, batch_id) > (?, ?)");
            args.add(Cursor.uuid(after.get(0)));
            args.add(Cursor.uuid(after.get(1)));
        }
        // The primary key (location_id, product_id, batch_id) is exactly this order. Not product
        // code: that is catalog's column, and rule 4 keeps catalog's table out of this query.
        sql.append(" ORDER BY product_id, batch_id LIMIT ?");
        args.add(size + 1);
        List<BalanceRow> fetched = jdbc.query(sql.toString(), (rs, _) -> new BalanceRow(
                rs.getObject("location_id", UUID.class), rs.getObject("product_id", UUID.class),
                rs.getObject("batch_id", UUID.class), rs.getBigDecimal("quantity_on_hand"),
                rs.getBigDecimal("quantity_reserved"), rs.getBigDecimal("avg_unit_cost"),
                rs.getBigDecimal("total_value"), rs.getLong("version")), args.toArray());

        Map<UUID, ProductSummary> names = products.summariesOf(
                fetched.stream().map(BalanceRow::productId).distinct().toList());
        Map<UUID, UomSummary> baseUnits = baseUnitsOf(fetched.stream().map(BalanceRow::productId).distinct().toList());
        return CursorPage.of(fetched, size, row -> row.view(place, names, baseUnits),
                last -> Cursor.encode("stock-balances", last.productId(), last.batchId()));
    }

    /** A balance row as read; {@code batchId} still the internal nil sentinel for an untracked product. */
    private record BalanceRow(UUID locationId, UUID productId, UUID batchId, BigDecimal onHand,
                              BigDecimal reserved, BigDecimal avgUnitCost, BigDecimal totalValue, long version) {

        StockBalanceListView view(LocationRef place, Map<UUID, ProductSummary> names, Map<UUID, UomSummary> baseUnits) {
            ProductSummary product = names.get(productId);
            if (product == null) {
                throw new IllegalStateException("stock balance references missing product " + productId);
            }
            return new StockBalanceListView(locationId, place, productId, product.code(), product.name(),
                    baseUnits.get(productId).id(), baseUnits.get(productId).code(),
                    StockBalance.NIL_BATCH.equals(batchId) ? null : batchId, onHand, reserved, avgUnitCost,
                    totalValue, version);
        }
    }

    /**
     * The ledger itself, keyset-paginated on {@code (occurred_at, id)} — business time first, id as
     * the tiebreak, both descending. Plan 09 specified an {@code occurred_at} cursor and this is
     * that: {@code occurred_at} is a caller-supplied field (rule 9), so a backdated stock count
     * must read in its business position, not where it happened to be inserted.
     * {@code stock_movement_page_idx} covers the order exactly.
     */
    @Transactional(readOnly = true)
    public CursorPage<StockMovementListView> movements(UUID locationId, UUID productId,
                                                       AdjustmentReason reasonCode, Instant from, Instant to,
                                                       String cursor, int limit) {
        LocationRef place = locationRef(requireLocationReadable(locationId));
        int capped = Cursor.limit(limit);
        List<String> after = Cursor.decode(cursor, "stock-movements", 2);
        Instant cursorOccurredAt = after == null ? null : Cursor.instant(after.get(0));
        UUID cursorId = after == null ? null : Cursor.uuid(after.get(1));
        String reasonCodeParam = reasonCode == null ? null : reasonCode.name();
        Timestamp cursorTs = toTimestamp(cursorOccurredAt);

        List<StockMovementView> fetched = jdbc.query(MOVEMENTS_PAGE_SQL, MOVEMENT_ROW_MAPPER,
                locationId, productId, productId, reasonCodeParam, reasonCodeParam,
                toTimestamp(from), toTimestamp(from), toTimestamp(to), toTimestamp(to),
                cursorTs, cursorTs, cursorId, capped + 1);

        // Product names for the page in one published lookup (core plan 19b), not one per row.
        Map<UUID, ProductSummary> names = products.summariesOf(
                fetched.stream().map(StockMovementView::productId).distinct().toList());
        Map<UUID, UomSummary> baseUnits = baseUnitsOf(fetched.stream().map(StockMovementView::productId).distinct().toList());
        return CursorPage.of(fetched, capped, movement -> {
                    ProductSummary product = names.get(movement.productId());
                    if (product == null) {
                        throw new IllegalStateException("stock movement " + movement.id()
                                + " references missing product " + movement.productId());
                    }
                    return StockMovementListView.of(movement, place, product.code(), product.name(),
                            baseUnits.get(movement.productId()));
                },
                last -> Cursor.encode("stock-movements", last.occurredAt(), last.id()));
    }

    /**
     * The base unit of each product, for a page - two published lookups however many rows (core plan 34, F-010). Every
     * quantity in the stock ledger is in the product's base unit; the row says which, so a screen never has to ask.
     */
    private Map<UUID, UomSummary> baseUnitsOf(List<UUID> productIds) {
        Map<UUID, UUID> baseOf = products.baseUomsOf(productIds);
        Map<UUID, UomSummary> byUom = uoms.summariesOf(baseOf.values());
        Map<UUID, UomSummary> byProduct = new java.util.HashMap<>();
        baseOf.forEach((product, uom) -> {
            UomSummary summary = byUom.get(uom);
            if (summary == null) {
                throw new IllegalStateException("product " + product + " has a base unit " + uom + " that does not exist");
            }
            byProduct.put(product, summary);
        });
        return byProduct;
    }

    @Override
    public BigDecimal onHand(UUID locationId, UUID productId, UUID batchId) {
        UUID resolved = batchId == null ? StockBalance.NIL_BATCH : batchId;
        return balances.findByLocationIdAndProductIdAndBatchId(locationId, productId, resolved)
                .map(b -> b.getQuantityOnHand())
                .orElse(BigDecimal.ZERO);
    }

    @Override
    public BigDecimal available(UUID locationId, UUID productId, UUID batchId) {
        UUID resolved = batchId == null ? StockBalance.NIL_BATCH : batchId;
        return balances.findByLocationIdAndProductIdAndBatchId(locationId, productId, resolved)
                .map(b -> b.getQuantityOnHand().subtract(b.getQuantityReserved()))
                .orElse(BigDecimal.ZERO);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Sums across every {@code ACTIVE} batch of a batch-tracked product, <strong>plus</strong>
     * the single nil-sentinel balance row when the product is untracked — plan 11's design review
     * caught this live: the naive "join to batch" version returned zero for every untracked SKU,
     * which is most of a grocery/FMCG distributor's catalogue.
     */
    @Override
    public BigDecimal availableAcrossBatches(UUID locationId, UUID productId) {
        if (!products.isBatchTracked(productId)) {
            return available(locationId, productId, StockBalance.NIL_BATCH);
        }
        // One aggregate query, not one available() call per ACTIVE batch — measured by the plan 11
        // module-auditor pass as a real N+1 (3 statements for 1 batch, 12 for 10) on the method a
        // sales availability check calls once per order line.
        BigDecimal sum = jdbc.queryForObject(AVAILABLE_ACROSS_BATCHES_SQL, BigDecimal.class,
                locationId, productId);
        return sum == null ? BigDecimal.ZERO : sum;
    }

    @Override
    public Map<UUID, BigDecimal> availableAcrossBatches(UUID locationId, Collection<UUID> productIds) {
        if (productIds.isEmpty()) {
            return Map.of();
        }
        UUID[] ids = Set.copyOf(productIds).toArray(UUID[]::new);
        // Whether a product is batch-tracked is the catalog's word, exactly as for the one-product method: a product whose
        // flag changed after it was stocked may keep rows of the other kind, and those must not be counted.
        UUID[] tracked = products.batchTrackedOf(List.of(ids)).toArray(UUID[]::new);
        Map<UUID, BigDecimal> available = new HashMap<>();
        jdbc.query(AVAILABLE_ACROSS_BATCHES_MANY_SQL, rs -> {
            available.put(rs.getObject("product_id", UUID.class), rs.getBigDecimal("available"));
        }, tracked, StockBalance.NIL_BATCH, StockBalance.NIL_BATCH, locationId, ids);
        return available;
    }

    /**
     * The same two readings as the single-product method. A batch-tracked product counts its real batches that are
     * {@code ACTIVE}, each at least zero (a nil-batch row it may still carry is ignored); any other product counts its nil
     * batch row, on-hand minus reserved, which can be negative (a real-batch row it may still carry is ignored).
     */
    private static final String AVAILABLE_ACROSS_BATCHES_MANY_SQL = """
            SELECT b.product_id AS product_id,
                   SUM(CASE WHEN b.product_id = ANY(?)
                                THEN CASE WHEN b.batch_id <> ? AND bt.status = 'ACTIVE'
                                          THEN GREATEST(b.quantity_on_hand - b.quantity_reserved, 0) ELSE 0 END
                            ELSE CASE WHEN b.batch_id = ?
                                      THEN b.quantity_on_hand - b.quantity_reserved ELSE 0 END
                       END) AS available
            FROM inventory.stock_balance b
            LEFT JOIN inventory.batch bt ON bt.id = b.batch_id
            WHERE b.location_id = ? AND b.product_id = ANY(?)
            GROUP BY b.product_id
            """;

    private static final String AVAILABLE_ACROSS_BATCHES_SQL = """
            SELECT COALESCE(SUM(GREATEST(b.quantity_on_hand - b.quantity_reserved, 0)), 0)
            FROM inventory.stock_balance b
            JOIN inventory.batch bt ON bt.id = b.batch_id
            WHERE b.location_id = ? AND b.product_id = ? AND bt.status = 'ACTIVE'
            """;

    @Override
    public BigDecimal availableAcrossBatchesNotExpiringBefore(UUID locationId, UUID productId,
                                                               Instant notExpiringBefore) {
        if (!products.isBatchTracked(productId)) {
            return available(locationId, productId, StockBalance.NIL_BATCH);
        }
        ZoneId zone = organizations.timezoneOf(requireActiveLocation(locationId).organizationId());
        LocalDate shelfLifeFloor = notExpiringBefore.atZone(zone).toLocalDate();
        BigDecimal sum = jdbc.queryForObject(AVAILABLE_ACROSS_BATCHES_NOT_EXPIRING_BEFORE_SQL,
                BigDecimal.class, locationId, productId, shelfLifeFloor);
        return sum == null ? BigDecimal.ZERO : sum;
    }

    private static final String AVAILABLE_ACROSS_BATCHES_NOT_EXPIRING_BEFORE_SQL = """
            SELECT COALESCE(SUM(GREATEST(b.quantity_on_hand - b.quantity_reserved, 0)), 0)
            FROM inventory.stock_balance b
            JOIN inventory.batch bt ON bt.id = b.batch_id
            WHERE b.location_id = ? AND b.product_id = ? AND bt.status = 'ACTIVE'
              AND (bt.expires_on IS NULL OR bt.expires_on >= ?)
            """;

    // ---------------------------------------------------------------- helpers

    /**
     * Package-visible (not {@code private}) so {@code ReservationServiceImpl} reuses it rather than
     * duplicating it — the same location validity check {@link StockLedger#post} already enforces
     * as its own invariant, plan 11's {@code reserve()} needs identically.
     *
     * @return the location once confirmed active and not the system "In transit" location; it carries
     *         the organization it belongs to.
     */
    LocationView requireActiveLocation(UUID locationId) {
        return locations.findById(locationId)
                .filter(InventoryService::usable)
                .orElseThrow(() -> inactive(locationId));
    }

    /**
     * Stock may arrive only where the location is able to hold it (rule 18: the location must be <em>able</em>,
     * then the person <em>allowed</em>). Stock can always leave - switching the capability off never strands
     * what is already there - so this is asked for arrivals only.
     */
    static void requireCanHold(LocationView location) {
        if (!location.can(LocationCapability.HOLD_STOCK)) {
            throw DomainException.conflict(LOCATION_CANNOT_HOLD_STOCK,
                    location.name() + " (" + location.code() + ") is not set up to hold stock. Switch on \"holds "
                            + "stock\" for it in Locations, or choose another location.",
                    Map.of("locationId", location.id().toString()));
        }
    }

    /** Active and not the system transit location: the test every ordinary stock document applies. */
    static boolean usable(LocationView location) {
        return location.status().isActive() && !location.isSystem();
    }

    /**
     * Holds the location against a concurrent archive until this transaction ends (core plan 25): called by every
     * command that makes the location "in use" - stock arriving, stock set aside, a transfer opened. Refuses a
     * location archived since it was read, from the locked row itself.
     */
    void holdInUse(LocationView location) {
        if (!locations.holdActive(location.id())) {
            throw inactive(location.id());
        }
    }

    private static boolean issuing(MovementType type) {
        return !type.isReceiving();
    }

    /** Whether the location may be driven below zero: its own setting, else the default (deny). */
    private boolean allowsNegativeStock(UUID locationId) {
        return settings.findAllowNegativeStockByLocationId(locationId).orElse(false);
    }

    private static LocationView requireUsable(LocationView point) {
        if (!usable(point)) {
            throw inactive(point.id());
        }
        return point;
    }

    private static DomainException inactive(UUID locationId) {
        return DomainException.conflict(LOCATION_INACTIVE,
                "location " + locationId + " does not exist, is archived, or is the system transit location",
                Map.of("locationId", locationId.toString()));
    }

    /**
     * The product must exist, be active, and belong to {@code organizationId} — the location's
     * organization. All three failures report {@code PRODUCT_INACTIVE} identically, so a caller
     * cannot use the response to learn whether some other organization's product id is real.
     * Package-visible for {@code ReservationServiceImpl} — see {@link #requireActiveLocation}.
     */
    void requireProductInOrganization(UUID productId, UUID organizationId) {
        boolean ok = products.existsAndActive(productId)
                && products.organizationOf(productId).map(organizationId::equals).orElse(false);
        if (!ok) {
            throw DomainException.conflict(PRODUCT_INACTIVE,
                    "product " + productId + " does not exist, is archived, or belongs to another organization",
                    Map.of("productId", productId.toString()));
        }
    }

    private static StockMovementView toMovementView(StockMovement movement) {
        UUID batchId = StockBalance.NIL_BATCH.equals(movement.getBatchId()) ? null : movement.getBatchId();
        return new StockMovementView(
                movement.getId(),
                movement.getLocationId(),
                movement.getOrgUnitId(),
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
                movement.getCreatedAt(),
                movement.getCreatedBy());
    }

    private static Timestamp toTimestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    // Every predicate is `(? IS NULL OR column = ?)`, the same shape AuditLogQuery.PAGE_SQL uses,
    // for the same reason: one statement serves every combination of filters. The keyset predicate
    // uses PostgreSQL row comparison — `(occurred_at, id) < (?, ?)` — so the pair is walked as one
    // ordered key, matching stock_movement_page_idx.
    private static final String MOVEMENTS_PAGE_SQL = """
            SELECT id, location_id, org_unit_id, product_id, batch_id, quantity, unit_cost, total_cost,
                   movement_type, reason_code, reason_detail, source_doc_type, source_doc_id,
                   occurred_at, created_at, created_by
            FROM inventory.stock_movement
            WHERE location_id = ?
              AND (CAST(? AS uuid) IS NULL OR product_id = CAST(? AS uuid))
              AND (CAST(? AS varchar) IS NULL OR reason_code = CAST(? AS varchar))
              AND (CAST(? AS timestamptz) IS NULL OR occurred_at >= CAST(? AS timestamptz))
              AND (CAST(? AS timestamptz) IS NULL OR occurred_at <= CAST(? AS timestamptz))
              AND (CAST(? AS timestamptz) IS NULL
                   OR (occurred_at, id) < (CAST(? AS timestamptz), CAST(? AS uuid)))
            ORDER BY occurred_at DESC, id DESC
            LIMIT ?
            """;

    private static final RowMapper<StockMovementView> MOVEMENT_ROW_MAPPER = InventoryService::mapMovementRow;

    private static StockMovementView mapMovementRow(ResultSet rs, int rowNum) throws SQLException {
        UUID rawBatch = rs.getObject("batch_id", UUID.class);
        UUID batchId = rawBatch == null || StockBalance.NIL_BATCH.equals(rawBatch) ? null : rawBatch;
        String reasonCode = rs.getString("reason_code");
        return new StockMovementView(
                rs.getObject("id", UUID.class),
                rs.getObject("location_id", UUID.class),
                rs.getObject("org_unit_id", UUID.class),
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
                rs.getTimestamp("created_at").toInstant(),
                rs.getObject("created_by", UUID.class));
    }
}
