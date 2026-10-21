package com.oakebase.sales.internal.service;

import com.oakebase.accounting.api.command.JournalCommand;
import com.oakebase.accounting.api.command.JournalLineCommand;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.PostingContext;
import com.oakebase.accounting.api.type.SourceDocType;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.catalog.api.view.ProductSummary;
import com.oakebase.customer.api.view.CustomerSummary;
import com.oakebase.inventory.api.command.ConsumeReservationCommand;
import com.oakebase.inventory.api.command.PostMovementCommand;
import com.oakebase.inventory.api.command.ReservationService;
import com.oakebase.inventory.api.command.ReserveStockCommand;
import com.oakebase.inventory.api.command.StockLedger;
import com.oakebase.inventory.api.query.ReservationQuery;
import com.oakebase.inventory.api.query.StockAvailabilityQuery;
import com.oakebase.inventory.api.type.MovementType;
import com.oakebase.inventory.api.type.ReservationStatus;
import com.oakebase.inventory.api.view.StockMovementView;
import com.oakebase.inventory.api.view.StockReservationView;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.jdbc.DocumentKeyset;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.sequence.SequenceRef;
import com.oakebase.platform.api.sequence.SequenceService;
import com.oakebase.platform.api.web.Cursor;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.sales.api.type.InvoiceStatus;
import com.oakebase.sales.internal.domain.Delivery;
import com.oakebase.sales.internal.domain.DeliveryLine;
import com.oakebase.sales.internal.domain.SalesOrder;
import com.oakebase.sales.internal.domain.SalesOrderLine;
import com.oakebase.sales.internal.permission.SalesPermission;
import com.oakebase.sales.internal.persistence.DeliveryLineRepository;
import com.oakebase.sales.internal.persistence.DeliveryRepository;
import com.oakebase.sales.internal.persistence.SalesInvoiceLineRepository;
import com.oakebase.sales.internal.service.command.DeliveryLineCommand;
import com.oakebase.sales.internal.service.command.RecordDeliveryCommand;
import com.oakebase.sales.internal.web.view.DeliveryLineResponse;
import com.oakebase.sales.internal.web.view.DeliveryResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.oakebase.sales.internal.error.SalesError.CANNOT_REVERSE_A_REVERSAL;
import static com.oakebase.sales.internal.error.SalesError.DELIVERY_ALREADY_INVOICED;
import static com.oakebase.sales.internal.error.SalesError.DELIVERY_ALREADY_REVERSED;
import static com.oakebase.sales.internal.error.SalesError.DELIVERY_NOT_FOUND;
import static com.oakebase.sales.internal.error.SalesError.DELIVERY_RESERVATION_INSUFFICIENT;
import static com.oakebase.sales.internal.error.SalesError.SALES_ORDER_LINE_NOT_FOUND;
import static com.oakebase.sales.internal.error.SalesError.SALES_ORDER_NOT_FOUND;

/**
 * The transaction boundary for {@link Delivery} — one command, one transaction, spanning three
 * modules by necessity (rule 5): lock the {@link SalesOrder}, draw down its reservation(s), post
 * {@code Dr COGS / Cr Inventory} at the cost the stock ledger itself returns for each issue.
 *
 * <p>{@code SalesPermission.SELL} is checked at the order's own location (mirrors
 * {@code purchasing.RECEIVE}'s reasoning) — {@link SalesOrderService#lockForDelivery} is
 * deliberately unguarded (see its own javadoc); the READ-then-404-then-{@code SELL} check happens
 * here instead, in {@link #doDeliver(RecordDeliveryCommand)}, before anything about the locked
 * order is revealed (rule 16) — an earlier version of this class javadoc claimed the check already
 * happened in {@code lockForDelivery}, which it never did (module-auditor).
 */
@Service
@Transactional(readOnly = true)
public class DeliveryService {

    private static final Logger log = LoggerFactory.getLogger(DeliveryService.class);

    private final DeliveryRepository deliveries;
    private final DeliveryLineRepository deliveryLines;
    private final SalesOrderService salesOrders;
    private final ReservationQuery reservationQuery;
    private final ReservationService reservationService;
    private final StockAvailabilityQuery availability;
    private final StockLedger stockLedger;
    private final PostingService posting;
    private final LedgerQuery ledger;
    private final SalesRequiredAccounts requiredAccounts;
    private final SalesInvoiceLineRepository invoiceLines;
    private final SequenceService sequences;
    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final IdempotencyGuard idempotency;
    private final SalesMetrics metrics;
    private final SalesLabels labels;
    private final JdbcTemplate jdbc;
    private final SalesValidation validation;
    private final SalesListPlaces places;

    DeliveryService(DeliveryRepository deliveries, DeliveryLineRepository deliveryLines,
                    SalesOrderService salesOrders, ReservationQuery reservationQuery,
                    ReservationService reservationService, StockAvailabilityQuery availability,
                    StockLedger stockLedger, PostingService posting, LedgerQuery ledger,
                    SalesRequiredAccounts requiredAccounts, SalesInvoiceLineRepository invoiceLines,
                    SequenceService sequences, AuthorizationService authorization, AuditLog audit,
                    IdempotencyGuard idempotency, SalesMetrics metrics, SalesLabels labels,
                    JdbcTemplate jdbc, SalesValidation validation, SalesListPlaces places) {
        this.places = places;
        this.validation = validation;
        this.labels = labels;
        this.jdbc = jdbc;
        this.deliveries = deliveries;
        this.deliveryLines = deliveryLines;
        this.salesOrders = salesOrders;
        this.reservationQuery = reservationQuery;
        this.reservationService = reservationService;
        this.availability = availability;
        this.stockLedger = stockLedger;
        this.posting = posting;
        this.ledger = ledger;
        this.requiredAccounts = requiredAccounts;
        this.invoiceLines = invoiceLines;
        this.sequences = sequences;
        this.authorization = authorization;
        this.audit = audit;
        this.idempotency = idempotency;
        this.metrics = metrics;
    }

    // ---------------------------------------------------------------- commands

    @Transactional
    public IdempotentResult<DeliveryResponse> deliver(String idempotencyKey, RecordDeliveryCommand command) {
        return idempotency.execute("sales.delivery.deliver", scopedKey(idempotencyKey),
                command, 201, DeliveryResponse.class, () -> doDeliver(command));
    }

    /** Package-visible for {@code QuickSaleService} — takes the already-locked, already-confirmed
     *  order (created moments earlier in the same transaction) directly. Grabs its own {@code DLV-}
     *  number. */
    Delivery doDeliver(SalesOrder order, RecordDeliveryCommand command) {
        return doDeliver(order, command, null);
    }

    /** As {@link #doDeliver(SalesOrder, RecordDeliveryCommand)}, but takes an already-allocated
     *  {@code DLV-} number instead of grabbing its own when {@code preAllocatedDeliveryNo} is
     *  non-null — see {@code SalesOrderService.doCreate}'s twin overload and {@code
     *  QuickSaleService.doSell}'s own javadoc for why. */
    Delivery doDeliver(SalesOrder order, RecordDeliveryCommand command, String preAllocatedDeliveryNo) {
        List<SalesOrder.DeliveryLine> requested = command.lines().stream()
                .map(l -> new SalesOrder.DeliveryLine(l.salesOrderLineId(), l.quantity()))
                .toList();
        // Validated and applied against the locked order before anything is written — an
        // OVER_DELIVERY must leave no Delivery, no stock movement and no journal entry behind.
        order.recordDelivery(requested);
        salesOrders.save(order);

        String deliveryNo = preAllocatedDeliveryNo != null ? preAllocatedDeliveryNo
                : sequences.next(SequenceRef.of(order.getOrganizationId(), "DELIVERY", "DLV-"));
        Delivery delivery = Delivery.open(order.getOrganizationId(), order.getLocationId(),
                validation.orgUnitOf(order.getLocationId()), order.getCustomerId(), order.getId(), deliveryNo,
                command.occurredAt(), command.memo(), authorization.current().id());
        delivery = deliveries.saveAndFlush(delivery);

        // Merged by salesOrderLineId before consuming — module-auditor, live: iterating
        // command.lines() unmerged called the consumption logic twice for one order line named
        // twice in the same request (e.g. 4 + 3, both individually under the 10 remaining, exactly
        // the same-request double-claim shape order.recordDelivery's own summing already closes one
        // layer up). The second call could draw from the same reservation/batch the first already
        // did, producing two DeliveryLine rows for the same (delivery, order line, batch) and
        // failing on delivery_line_once_per_batch — a raw constraint violation instead of a clean
        // request. Nothing is written before this runs, so a legal merged request still fails
        // cleanly if the true total is not coverable.
        Map<UUID, BigDecimal> mergedLines = new LinkedHashMap<>();
        for (DeliveryLineCommand line : command.lines()) {
            mergedLines.merge(line.salesOrderLineId(), line.quantity(), BigDecimal::add);
        }
        consumeAllAgainstReservations(delivery, order, mergedLines);
        delivery = deliveries.saveAndFlush(delivery);

        postCogsJournalEntry(delivery);
        metrics.documentPosted("delivery");
        return delivery;
    }

    private DeliveryResponse doDeliver(RecordDeliveryCommand command) {
        SalesOrder order = salesOrders.lockForDelivery(command.salesOrderId());
        // Confirmed visible (404, not 403 — rule 16) before anything about this order — including
        // whether it belongs to the caller's own location's organization — is revealed. Without
        // this, a caller holding SELL at their own location could probe any sales order id and
        // learn from a plain 403 that it exists in some other organization — the exact oracle rule
        // 16 forbids, mirrored from GoodsReceiptService.doReceive's identical check.
        if (!authorization.has(SalesPermission.READ, ScopeRef.location(order.getLocationId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", command.salesOrderId(),
                    Map.of("permission", SalesPermission.READ.code(),
                            "scopeType", "LOCATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(SALES_ORDER_NOT_FOUND, "sales order", command.salesOrderId());
        }
        authorization.require(SalesPermission.SELL, ScopeRef.location(order.getLocationId()));
        return toResponse(doDeliver(order, command));
    }

    @Transactional
    public IdempotentResult<DeliveryResponse> reverse(String idempotencyKey, UUID id, Instant occurredAt) {
        return idempotency.execute("sales.delivery.reverse", scopedKey(idempotencyKey),
                Map.of("id", id.toString(), "occurredAt", occurredAt.toString()),
                201, DeliveryResponse.class, () -> doReverse(id, occurredAt));
    }

    private DeliveryResponse doReverse(UUID id, Instant occurredAt) {
        Delivery original = requireReadable(id);
        authorization.require(SalesPermission.SELL, ScopeRef.location(original.getLocationId()));
        // A reversal mirror carries its own reversalOfId; reversing it a second time would call
        // order.recordReversal on quantities already reversed once, driving deliveredQuantity
        // negative and hitting the raw DB CHECK constraint before Delivery.reverse()'s own guard
        // ever runs (module-auditor, live: 409 COMMON.VALIDATION_FAILED instead of the intended
        // SALES.CANNOT_REVERSE_A_REVERSAL). Checked here, first, before anything is touched.
        if (original.getReversalOfId() != null) {
            throw new DomainException(CANNOT_REVERSE_A_REVERSAL,
                    "delivery " + original.getDeliveryNo() + " is itself a reversal and cannot be "
                            + "reversed");
        }
        if (deliveries.existsByReversalOfId(id)) {
            throw alreadyReversed(original);
        }

        // Locks every line of this delivery, sorted by id — the same lock and ordering
        // SalesInvoiceService.doRecord takes before its own already-reversed check, so the two can
        // never both pass concurrently. Without this, doReverse's only guard was an unlocked read of
        // invoiceLines.sumQuantityByDeliveryLineId, and doRecord's own lock is on the delivery line,
        // not anything doReverse touched — module-auditor, live: an invoice and a reversal of the
        // same delivery both returned 201, AR and revenue posted for stock physically back on the
        // shelf. Whichever side acquires these locks first now wins; the other blocks until it
        // commits, then re-reads and correctly refuses. The same lock also serializes two concurrent
        // reversals of this same delivery against each other.
        original.getLines().stream().map(DeliveryLine::getId).sorted()
                .forEach(deliveryLines::findForUpdate);

        // Re-checked now that the lines are locked — module-auditor, third pass, live: the early
        // check above is read-then-write with nothing serializing it, so two concurrent reverses of
        // the same delivery could both pass it and both block on the line lock above instead. The
        // loser, once unblocked, used to sail past this point, call order.recordReversal on
        // quantities already reversed once, and hit the raw sales_order_line_delivered_not_negative
        // CHECK constraint — a 409 COMMON.VALIDATION_FAILED instead of the correct
        // DELIVERY_ALREADY_REVERSED. With the lines now locked, this read is authoritative: the
        // winner's mirror is already committed and visible by the time the loser reaches here.
        if (deliveries.existsByReversalOfId(id)) {
            throw alreadyReversed(original);
        }

        // A line already billed on a sales invoice must not be reversible — doing so would receive
        // the stock back in and give the SalesOrder its capacity back while the invoice's own
        // Dr AR / Cr Sales Revenue entry keeps standing, leaving AR and revenue permanently
        // overstated for goods that no longer left the location. Correcting an invoiced delivery is
        // a manual adjusting entry, not this — mirrors GoodsReceiptService.doReverse's identical
        // guard, learning from that history rather than shipping without it this time.
        boolean anyLineInvoiced = invoiceLines.existsByDeliveryLineIdIn(
                original.getLines().stream().map(DeliveryLine::getId).toList());
        if (anyLineInvoiced) {
            throw new DomainException(DELIVERY_ALREADY_INVOICED,
                    "delivery " + original.getDeliveryNo() + " has at least one line already billed "
                            + "on a sales invoice");
        }

        SalesOrder order = salesOrders.lockForDelivery(original.getSalesOrderId());
        List<SalesOrder.DeliveryLine> reversedLines = original.getLines().stream()
                .map(l -> new SalesOrder.DeliveryLine(l.getSalesOrderLineId(), l.getQuantity()))
                .toList();
        order.recordReversal(reversedLines);
        salesOrders.save(order);

        String deliveryNo = sequences.next(SequenceRef.of(original.getOrganizationId(), "DELIVERY", "DLV-"));
        Delivery mirror = original.reverse(deliveryNo, occurredAt,
                "Reversal of " + original.getDeliveryNo(), authorization.current().id());

        Delivery saved;
        try {
            saved = deliveries.saveAndFlush(mirror);
        } catch (DataIntegrityViolationException e) {
            // Both existsByReversalOfId checks above (the early one and the one repeated right after
            // the delivery-line lock) are now backed by that lock for the common case — this catch is
            // a pure backstop for whatever gap the lock doesn't cover, not the primary defence it was
            // before the lock was added. delivery_reversal_once_idx is the database twin — translate
            // the loser's generic constraint violation into DELIVERY_ALREADY_REVERSED, mirroring
            // GoodsReceiptService.doReverse's identical race.
            String message = e.getMostSpecificCause().getMessage();
            if (message != null && message.contains("delivery_reversal_once_idx")) {
                throw alreadyReversed(original);
            }
            throw e;
        }

        // Locks EVERY stock_balance row that exists for each touched product, sorted by (productId,
        // batchId), before posting a single RECEIPT — module-auditor, fifth pass, live: the receipt
        // loop below and reReserveGivenBackCapacity's own reserve() calls are each internally
        // well-ordered, but they are still two SEPARATE phases; the receipt loop used to lock only
        // the batch(es) a line was originally delivered from, done and committed before re-reserve's
        // reserve() call locked its own (possibly different) candidate batches for the same product
        // afterward. A concurrent confirm() on that product, locking every candidate in the same
        // batch-id order all at once, could then hold the batch this reversal's receipt step wanted
        // first while itself wanting the one the receipt step already held — a genuine deadlock
        // between two well-ordered transactions, neither of which was wrong on its own. Taking every
        // candidate balance for each product up front — before receipt or re-reserve touches any of
        // them — means this transaction's own first lock already covers everything either later
        // phase could additionally want, so neither can block on the other's own later acquisition.
        List<UUID> touchedProductIds = saved.getLines().stream()
                .map(DeliveryLine::getProductId).distinct().sorted().toList();
        for (UUID productId : touchedProductIds) {
            reservationService.lockCandidateBalances(saved.getLocationId(), productId);
        }

        // Sorted by (productId, batchId), not the mirror's own line order (which mirrors the
        // original's FEFO consumption order) — module-auditor, fourth pass, live: posting these
        // RECEIPTs in FEFO order locked stock_balance rows in FEFO order, which can invert against a
        // concurrent reserve()/consume() call's batch-id order on the same product. Same fix, same
        // reasoning, as consumeAgainstReservations' own javadoc. Now largely redundant with the
        // up-front lock above (every row this loop touches is already held), kept because it is
        // still the right order to post in and costs nothing extra to state explicitly.
        List<DeliveryLine> lockOrderedForReceipt = saved.getLines().stream()
                .sorted(Comparator.comparing(DeliveryLine::getProductId)
                        .thenComparing(DeliveryService::resolvedBatchId,
                                Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();
        for (DeliveryLine line : lockOrderedForReceipt) {
            // Back to where it left: no HOLD_STOCK question - switching that off never strands a reversal.
            stockLedger.returnToStock(new PostMovementCommand(saved.getLocationId(), line.getProductId(),
                    resolvedBatchId(line), line.getQuantity(), line.getUnitCost(), MovementType.RECEIPT,
                    "DELIVERY", saved.getId(), saved.getOccurredAt(), saved.getOrgUnitId()));
        }

        reReserveGivenBackCapacity(order, saved);

        Optional<JournalEntryView> originalEntry = ledger
                .entriesForDocument(SourceDocType.DELIVERY, original.getId()).stream().findFirst();
        if (originalEntry.isPresent()) {
            posting.reverse(originalEntry.get().id(), occurredAt);
        } else if (original.totalCost().signum() == 0) {
            // Only a zero-cost delivery legitimately has no entry (postCogsJournalEntry); its
            // reversal still has to land in an open period.
            posting.requireOpenPeriod(original.getOrganizationId(), occurredAt);
        } else {
            throw new IllegalStateException(
                    "delivery " + original.getDeliveryNo() + " has no journal entry to reverse");
        }

        metrics.documentPosted("delivery_reversal");
        return toResponse(saved);
    }

    private static DomainException alreadyReversed(Delivery original) {
        return new DomainException(DELIVERY_ALREADY_REVERSED,
                "delivery " + original.getDeliveryNo() + " has already been reversed");
    }

    /** How long a re-reservation raised by a reversal survives — same window and reasoning as
     *  {@code SalesOrderService.RESERVATION_HOLD} (three days, not the original seven — see that
     *  constant's own javadoc), duplicated rather than exposed across services for one constant. */
    private static final java.time.Duration RESERVATION_HOLD = java.time.Duration.ofDays(3);

    /**
     * Re-reserves the capacity a reversal just gave back, one call per distinct order line touched
     * (never per mirror {@code DeliveryLine} — a FEFO-split original delivery leaves two mirror
     * lines for one order line, and re-checking a snapshot taken once before the whole loop used to
     * try reserving that same order line twice, the second call always hitting {@code
     * RESERVATION_ALREADY_HELD} against the first call's own just-committed reservation), so a later
     * delivery attempt against it can actually draw from it — module-auditor, live: without this at
     * all, the documented correction path ("reverse a mis-keyed delivery, then deliver correctly")
     * 500'd, because {@code order.recordReversal} restores the aggregate's own {@code remaining()}
     * capacity but nothing ever restored the reservation {@link #consumeAgainstReservations} needs
     * to actually fulfil it.
     *
     * <p>Skips a line entirely once {@link SalesOrder#canAcceptReservation} says no — module-auditor,
     * third pass, live: {@code recomputeStatus} never moves a {@code CLOSED} order back out of that
     * status, so reversing a delivery on one restored {@code remaining()} capacity that this method
     * used to re-reserve anyway, blocking real stock for the full hold window with nothing that could
     * ever deliver against it again.
     *
     * <p><strong>Pre-checks {@link StockAvailabilityQuery#availableAcrossBatchesNotExpiringBefore}
     * before ever calling {@code reserve}, rather than calling it and catching a failure.</strong>
     * Two other designs were tried and both failed, live, for reasons neither could be talked out of:
     * <ul>
     * <li>A plain {@code try/catch} around a direct call to {@code ReservationService.reserve} did
     * not work: {@code reserve} is {@code @Transactional} on another bean, so throwing from it marks
     * the shared transaction rollback-only the instant the exception leaves {@code reserve}'s own
     * proxy — before this method's {@code catch} ever runs. Catching the exception object does not
     * undo that mark; the whole reversal died with {@code UnexpectedRollbackException} at commit.
     * <li>Moving the call into a separate {@code REQUIRES_NEW} bean (mirrors {@code
     * identity.SessionRevocations}, which really does need exactly that) did not work either, for a
     * different reason: {@code doReverse} posts this delivery's stock {@code RECEIPT} — locking the
     * same {@code stock_balance} row this re-reservation needs — immediately before calling this
     * method. {@code REQUIRES_NEW} opens a genuinely separate connection/transaction; that connection
     * then blocks waiting for a row lock the caller's own (merely suspended, not committed)
     * transaction is still holding, while the caller is blocked waiting for the call to return.
     * Self-deadlock, reproduced live on every reversal that reached this method (thread dump: parked
     * inside {@code reserve}'s row lock wait, caller parked on the method call one frame up) —
     * {@code SessionRevocations} never hits this because its rows were never locked by its own caller.
     * </ul>
     * Checking availability first sidesteps both: nothing here ever calls {@code reserve} unless it
     * is already known to have enough to draw from, so there is normally nothing to catch and no
     * second transaction to deadlock against. The first version of this pre-check called
     * {@code availableAcrossBatches}, which does not apply {@code reserve}'s own shelf-life floor —
     * it counted a batch expiring tomorrow the same as one expiring next year — so a routine reversal
     * of ordinary, not-even-close-to-expiry stock could still pass the pre-check and then watch
     * {@code reserve} throw {@code INSUFFICIENT_STOCK} anyway, refusing the whole reversal with a
     * 409 that made no sense on an operation that was, if anything, adding stock back
     * (module-auditor/definition-of-done-auditor, third pass, live — not a narrow edge case, routine
     * for any product reversed within its last few days of shelf life).
     * {@code availableAcrossBatchesNotExpiringBefore} applies the identical floor {@code reserve}
     * itself will, so this pre-check and the call it gates now agree.
     */
    private void reReserveGivenBackCapacity(SalesOrder order, Delivery mirror) {
        Instant expiresAt = Instant.now().plus(RESERVATION_HOLD);
        Map<UUID, BigDecimal> touchedByOrderLine = new LinkedHashMap<>();
        for (DeliveryLine line : mirror.getLines()) {
            touchedByOrderLine.putIfAbsent(line.getSalesOrderLineId(), null);
        }
        // Sorted by product id — same cross-command lock-ordering reasoning as doDeliver's own sort;
        // this method also releases and re-reserves stock_balance-backed rows.
        List<UUID> sortedOrderLineIds = touchedByOrderLine.keySet().stream()
                .sorted(Comparator.comparing(lineId -> requireLine(order, lineId).getProductId()))
                .toList();
        // Read once, before any release: each line below releases and re-reserves only its own
        // reservations, so no line's group is changed by another line's iteration.
        Map<UUID, List<StockReservationView>> activeByLine = activeReservationsByLine(order);
        for (UUID orderLineId : sortedOrderLineIds) {
            SalesOrderLine orderLine = requireLine(order, orderLineId);
            if (!order.canAcceptReservation()) {
                log.warn("not re-reserving {} of product {} for sales order line {} after reversing "
                                + "delivery {} — order {} is {} and can no longer be delivered against",
                        orderLine.getOrderedQuantity().subtract(orderLine.getDeliveredQuantity()),
                        orderLine.getProductId(), orderLineId, mirror.getReversalOfId(),
                        order.getOrderNo(), order.getStatus());
                continue;
            }
            BigDecimal remaining = orderLine.getOrderedQuantity().subtract(orderLine.getDeliveredQuantity());
            if (remaining.signum() <= 0) {
                continue;
            }
            // Sorted by batch id before releasing — release() locks the same stock_balance row
            // consume()/reserve() do (module-auditor, fourth pass, live: findBySourceDoc carries no
            // ORDER BY, so this loop's lock order was whatever the database happened to return).
            List<StockReservationView> toRelease = activeByLine.getOrDefault(orderLineId, List.of()).stream()
                    .sorted(Comparator.comparing(StockReservationView::batchId,
                            Comparator.nullsFirst(Comparator.naturalOrder())))
                    .toList();
            for (StockReservationView reservation : toRelease) {
                reservationService.release(reservation.id());
            }
            BigDecimal available = availability.availableAcrossBatchesNotExpiringBefore(
                    mirror.getLocationId(), orderLine.getProductId(), expiresAt);
            // Reserve as much as is actually available, never nothing — module-auditor, fifth pass,
            // live: the release above already gave up whatever this line held ACTIVE before; skipping
            // the re-reserve entirely on a shortfall used to leave the line with LESS coverage than
            // it had walking into this reversal, not merely "not fully restored." Reproduced live: a
            // line holding 3 units of a still-genuinely-available product dropped to 0 held, purely
            // because the *full* remaining() (8) could not be covered — the 3 units that were always
            // coverable never got re-reserved. Reserving min(available, remaining) here can only ever
            // leave the line at least as covered as the release step found it.
            BigDecimal toReserve = remaining.min(available);
            if (toReserve.signum() <= 0) {
                log.warn("could not re-reserve any of {} for sales order line {} after reversing "
                                + "delivery {} — released its existing hold, but nothing is available "
                                + "across active batches not expiring before the hold ends; the next "
                                + "delivery attempt against this line will report "
                                + "DELIVERY_RESERVATION_INSUFFICIENT",
                        remaining, orderLineId, mirror.getReversalOfId());
                continue;
            }
            if (toReserve.compareTo(remaining) < 0) {
                log.warn("re-reserving only {} of {} for product {} on sales order line {} after "
                                + "reversing delivery {} — that is all that is available across active "
                                + "batches not expiring before the hold ends; the next delivery attempt "
                                + "against this line may still fall short and report "
                                + "DELIVERY_RESERVATION_INSUFFICIENT",
                        toReserve, remaining, orderLine.getProductId(), orderLineId,
                        mirror.getReversalOfId());
            }
            reservationService.reserve(new ReserveStockCommand(mirror.getLocationId(),
                    orderLine.getProductId(), null, toReserve, "SALES_ORDER", order.getId(),
                    orderLineId, expiresAt));
        }
    }

    /** One line's worth of a FEFO draw plan: which {@code ACTIVE} reservation to consume, and how
     *  much of it — decided before any lock is taken (see {@link #consumeAllAgainstReservations}). */
    private record Draw(SalesOrderLine orderLine, StockReservationView reservation, BigDecimal quantity) {
    }

    /**
     * Draws each requested line's quantity out of its own {@code ACTIVE} reservations, oldest
     * (lowest id — reservation/FEFO creation order) first, until covered — a single line's quantity
     * may need more than one {@code DeliveryLine} when {@link ReservationService#reserve} itself
     * split the hold across more than one batch at confirm time.
     *
     * <p><strong>FEFO decides which reservations and how much, for every line, entirely before any
     * lock is taken; batch id then decides the single global order the locking {@code consume}
     * calls run in across ALL of them — deliberately two different orderings, not one.</strong>
     * {@code ReservationServiceImpl.reserve} locks a product's candidate {@code stock_balance} rows
     * sorted by {@code batchId}. A batch received later (a larger, newer UUIDv7) can easily expire
     * sooner than one received earlier — different suppliers, different shelf lives, entirely
     * ordinary for a dairy distributor — so FEFO order and batch-id order are, in general, different
     * sequences over the very same set of batches. Module-auditor, third pass, live: consuming in
     * FEFO/reservation-id order per line used to mean the locks for ONE line's own draws were taken
     * in FEFO order — opposite to a concurrent {@code reserve} call's own batch-id order on the same
     * product. Fixed that round by sorting each line's own draws by batch id before executing them.
     *
     * <p>Module-auditor, fifth pass, live: sorting <em>within</em> each line was not enough either.
     * {@code sales_order_line} carries no {@code UNIQUE(sales_order_id, product_id)} — two lines of
     * the same product on one order are legal (the same ghee in two UoMs, say) — and the outer
     * product-id sort ({@code doDeliver}) leaves ties in whatever order the request or the map
     * iteration happened to produce. Two lines of one product, drawing from two different batches,
     * could then still lock those batches in one order across the two per-line calls while a
     * concurrent {@code confirm} locked them in the other, opposite, global order — the identical
     * class of deadlock, one level up. The fix removes the per-line locking boundary entirely: every
     * line's FEFO plan is built first (nothing locked yet, so a shortfall on any line still fails
     * before anything is written), then every draw from every line is executed together, sorted once
     * by {@code (productId, batchId)} — the same convention {@code reserve} itself uses, now applied
     * globally across the whole command rather than per line, so it can never invert.
     */
    private void consumeAllAgainstReservations(Delivery delivery, SalesOrder order,
                                               Map<UUID, BigDecimal> requestedByOrderLineId) {
        Map<UUID, List<StockReservationView>> activeByLine = activeReservationsByLine(order);
        List<Draw> allDraws = new ArrayList<>();
        for (Map.Entry<UUID, BigDecimal> entry : requestedByOrderLineId.entrySet()) {
            SalesOrderLine orderLine = requireLine(order, entry.getKey());
            allDraws.addAll(planDraws(orderLine, activeByLine.getOrDefault(orderLine.getId(), List.of()),
                    entry.getValue()));
        }

        List<Draw> lockOrdered = allDraws.stream()
                .sorted(Comparator.comparing((Draw draw) -> draw.orderLine().getProductId())
                        .thenComparing(draw -> draw.reservation().batchId(),
                                Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();
        for (Draw draw : lockOrdered) {
            StockMovementView movement = reservationService.consume(draw.reservation().id(),
                    new ConsumeReservationCommand(draw.quantity(), "DELIVERY", delivery.getId(),
                            delivery.getOccurredAt()));
            delivery.addLine(draw.orderLine().getId(), draw.orderLine().getProductId(),
                    draw.orderLine().getUomId(), movement.batchId(), movement.quantity().abs(),
                    movement.unitCost());
        }
    }

    /** The FEFO selection phase for one line — which of its {@code ACTIVE} reservations (already in
     *  FEFO order) to draw from and how much of each, with nothing locked and nothing written yet. */
    private static List<Draw> planDraws(SalesOrderLine orderLine, List<StockReservationView> active,
                                        BigDecimal requestedQuantity) {
        List<Draw> draws = new ArrayList<>();
        BigDecimal remaining = requestedQuantity;
        for (StockReservationView reservation : active) {
            if (remaining.signum() <= 0) {
                break;
            }
            BigDecimal toConsume = remaining.min(reservation.remaining());
            if (toConsume.signum() <= 0) {
                continue;
            }
            draws.add(new Draw(orderLine, reservation, toConsume));
            remaining = remaining.subtract(toConsume);
        }
        if (remaining.signum() > 0) {
            // order.recordDelivery already validated requestedQuantity against the order line's own
            // remaining capacity, so this is always a reservation shortfall, not a bad request —
            // reachable today when a prior reversal's own re-reservation fell short (either the
            // pre-check in reReserveGivenBackCapacity found less available than the line needed, or
            // the order could no longer accept a reservation at all — see that method's own javadoc)
            // and left this line under-covered. A named 409, never the raw 500 an
            // IllegalStateException used to surface — this is a business state, not a defect.
            throw new DomainException(DELIVERY_RESERVATION_INSUFFICIENT,
                    "sales order line " + orderLine.getId() + " has insufficient active reservation "
                            + "to cover a delivery of " + requestedQuantity + " (" + remaining
                            + " uncovered) — request a smaller quantity, or raise a new order for the "
                            + "remainder",
                    Map.of("salesOrderLineId", orderLine.getId(), "requested", requestedQuantity,
                            "uncovered", remaining));
        }
        return draws;
    }

    /** This order's {@code ACTIVE} reservations grouped by order line, each group in id order
     *  (reservation creation order, which is FEFO order). One query per command — module-auditor,
     *  sixth pass: each line used to re-read every reservation on the order, rows read growing with
     *  lines squared. */
    private Map<UUID, List<StockReservationView>> activeReservationsByLine(SalesOrder order) {
        return reservationQuery.findBySourceDoc("SALES_ORDER", order.getId()).stream()
                .filter(r -> r.status() == ReservationStatus.ACTIVE)
                .sorted(Comparator.comparing(StockReservationView::id))
                .collect(Collectors.groupingBy(StockReservationView::sourceDocLineId));
    }

    // ---------------------------------------------------------------- queries

    public DeliveryResponse getById(UUID id) {
        return toResponse(requireReadable(id));
    }

    /**
     * The organization's deliveries, newest first by {@code (occurred_at, id)} (core plan 18e).
     * Covers every location the caller's {@code SALES.READ} reaches, narrowed to {@code locationId} and/or to
     * deliveries stamped with {@code orgUnitId} or a unit beneath it (core plan 25). Out of scope reads as an empty page,
     * indistinguishable from "none yet" (rule 16). Filters combine; {@code from}/{@code to} are
     * inclusive. Reversals are deliveries too and appear with their {@code reversalOfId}.
     */
    @Transactional(readOnly = true)
    public CursorPage<DeliveryResponse> list(UUID organizationId, UUID locationId, UUID orgUnitId,
                                             UUID customerId, UUID salesOrderId, Instant from, Instant to,
                                             Set<InvoiceStatus> invoiceStatus, String q, String cursor, int limit) {
        Optional<List<DocumentKeyset.Condition>> where = places.conditions(organizationId, locationId, orgUnitId)
                .map(c -> DocumentKeyset.and(c, DocumentKeyset.containing(q, "delivery_no")));
        if (where.isEmpty()) {
            return CursorPage.empty();
        }
        int size = Cursor.limit(limit);
        List<DocumentKeyset.Row> rows = DocumentKeyset.page(jdbc, "sales.delivery", organizationId,
                filters(where.get(), customerId, salesOrderId, invoiceStatus),
                from, to, DocumentKeyset.after(cursor, LIST_TAG), size);
        List<DocumentKeyset.Row> kept = rows.size() > size ? rows.subList(0, size) : rows;
        Map<UUID, Delivery> byId = new HashMap<>();
        deliveries.findAllWithLinesByIdIn(kept.stream().map(DocumentKeyset.Row::id).toList())
                .forEach(d -> byId.put(d.getId(), d));
        List<DeliveryResponse> items = toResponses(kept.stream().map(r -> byId.get(r.id())).toList());
        return new CursorPage<>(items, rows.size() > size ? DocumentKeyset.next(LIST_TAG, kept.getLast()) : null);
    }

    private static final String LIST_TAG = "deliveries";

    /**
     * {@code invoiceStatus} of a delivery as SQL, over {@code sales} tables only — so unlike payment
     * status it filters the page directly and pages stay full. Must agree with {@link Billing#statusOf}
     * (a test lists every state both ways).
     */
    private static final String INVOICE_BY_STATUS_SQL = """
            (CASE
               WHEN reversal_of_id IS NOT NULL
                 OR EXISTS (SELECT 1 FROM sales.delivery r WHERE r.reversal_of_id = delivery.id) THEN 'NOT_BILLABLE'
               WHEN NOT EXISTS (SELECT 1 FROM sales.delivery_line dl
                                JOIN sales.sales_invoice_line il ON il.delivery_line_id = dl.id
                                WHERE dl.delivery_id = delivery.id) THEN 'NOT_INVOICED'
               WHEN EXISTS (SELECT 1 FROM sales.delivery_line dl
                            WHERE dl.delivery_id = delivery.id
                              AND dl.quantity > (SELECT COALESCE(SUM(il.quantity), 0) FROM sales.sales_invoice_line il
                                                 WHERE il.delivery_line_id = dl.id)) THEN 'PARTIALLY_INVOICED'
               ELSE 'INVOICED' END) = ANY (string_to_array(?, ','))""";

    private static List<DocumentKeyset.Condition> filters(List<DocumentKeyset.Condition> place, UUID customerId,
                                                          UUID salesOrderId, Set<InvoiceStatus> invoiceStatus) {
        List<DocumentKeyset.Condition> conditions = SalesOrderService.withPlaces(place,
                DocumentKeyset.filters("customer_id", customerId, "sales_order_id", salesOrderId));
        conditions.add(new DocumentKeyset.Condition(INVOICE_BY_STATUS_SQL,
                invoiceStatus == null || invoiceStatus.isEmpty() ? null
                        : invoiceStatus.stream().map(Enum::name).collect(java.util.stream.Collectors.joining(","))));
        return conditions;
    }

    // ---------------------------------------------------------------- helpers

    /** Dr COGS / Cr Inventory, one entry per delivery, at the cost each consumed reservation's own
     *  batch/moving-average actually carried (spec §9.6, sales side).
     *
     *  <p>Nothing is posted when that cost is zero (stock opened at cost 0, or a quantity small
     *  enough to round to 0.0000): a journal line must carry a debit or a credit, so an all-zero
     *  entry is refused by accounting, and there is no value to move anyway. The date is still
     *  checked against the fiscal calendar, with the same period lock posting takes — skipping the
     *  posting must not skip Test 8 (module-auditor/definition-of-done-auditor, seventh pass: a
     *  zero-cost delivery into a closed period, or a date with no period, was accepted).
     *  {@link #doReverse} mirrors this — no entry is exactly what a zero-cost delivery is expected
     *  to have. */
    private void postCogsJournalEntry(Delivery delivery) {
        BigDecimal total = delivery.totalCost();
        if (total.signum() == 0) {
            posting.requireOpenPeriod(delivery.getOrganizationId(), delivery.getOccurredAt());
            return;
        }
        UUID inventoryAccount = requiredAccounts.require(delivery.getOrganizationId(), AccountRole.INVENTORY);
        String description = "Delivery " + delivery.getDeliveryNo();

        // Cost of goods sold by the account the organization's posting rules choose for each product's category; with no
        // rule one line for the whole cost, as always. Inventory is a control account and stays one line.
        List<JournalLineCommand> lines = new ArrayList<>();
        PostingContext situation = PostingContext.at(delivery.getLocationId()).withOrgUnit(delivery.getOrgUnitId());
        for (SalesRequiredAccounts.Share share : requiredAccounts.split(delivery.getOrganizationId(), AccountRole.COGS, situation,
                delivery.getLines().stream().map(l -> new SalesRequiredAccounts.Part(l.getProductId(), l.totalCost())).toList())) {
            lines.add(new JournalLineCommand(share.account().accountId(), share.amount(), BigDecimal.ZERO, null, null, null, null,
                    description).chosenBy(share.account().ruleId()));
        }
        lines.add(new JournalLineCommand(inventoryAccount, BigDecimal.ZERO, total, null, null, null, null, description));

        posting.post(new JournalCommand(delivery.getOrganizationId(), delivery.getLocationId(), delivery.getOrgUnitId(),
                delivery.getOccurredAt(), SourceDocType.DELIVERY, delivery.getId(),
                "Delivery " + delivery.getDeliveryNo(), lines));
    }

    private static SalesOrderLine requireLine(SalesOrder order, UUID lineId) {
        return order.getLines().stream().filter(l -> l.getId().equals(lineId)).findFirst()
                .orElseThrow(() -> DomainException.notFound(SALES_ORDER_LINE_NOT_FOUND, "sales order line", lineId));
    }

    /** Same READ-then-404 shape as {@code SalesOrderService.requireReadable}: confirmed to exist
     *  only once the caller is known to hold {@code SALES.READ} at this delivery's location (an
     *  organization grant covers it), so an out-of-scope id and a nonexistent one are
     *  indistinguishable (rule 16). */
    private Delivery requireReadable(UUID id) {
        Delivery delivery = deliveries.findById(id)
                .orElseThrow(() -> DomainException.notFound(DELIVERY_NOT_FOUND, "delivery", id));
        if (!authorization.has(SalesPermission.READ, ScopeRef.location(delivery.getLocationId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", id,
                    Map.of("permission", SalesPermission.READ.code(),
                            "scopeType", "LOCATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(DELIVERY_NOT_FOUND, "delivery", id);
        }
        return delivery;
    }

    private String scopedKey(String idempotencyKey) {
        return authorization.current().id() + ":" + idempotencyKey;
    }

    /** Package-visible for {@code QuickSaleService} — same reasoning as
     *  {@code SalesOrderService.toResponse}. */
    DeliveryResponse toResponse(Delivery delivery) {
        return toResponses(List.of(delivery)).getFirst();
    }

    /** Every code and name the page shows, resolved once for the whole page (one lookup per type). */
    private List<DeliveryResponse> toResponses(List<Delivery> page) {
        SalesLabels.Request request = labels.request().baseUnits();
        for (Delivery delivery : page) {
            request.location(delivery.getLocationId()).customer(delivery.getCustomerId())
                    .deliveryPoints(delivery.getOrganizationId());
            delivery.getLines().forEach(line -> request.product(line.getProductId()).uom(line.getUomId()));
        }
        SalesLabels.Labels names = request.resolve();
        Billing billing = billingOf(page);
        return page.stream().map(delivery -> toResponse(delivery, names, billing)).toList();
    }

    /** What the invoices have billed against a page's delivery lines, and which deliveries can never
     *  be billed — two queries for the whole page (core plan 21f). */
    private Billing billingOf(List<Delivery> page) {
        List<UUID> lineIds = page.stream().flatMap(d -> d.getLines().stream()).map(DeliveryLine::getId).toList();
        Map<UUID, BigDecimal> billed = new HashMap<>();
        Set<UUID> reversed = Set.of();
        if (!lineIds.isEmpty()) {
            for (Object[] row : invoiceLines.sumQuantityByDeliveryLineIds(lineIds)) {
                billed.put((UUID) row[0], (BigDecimal) row[1]);
            }
            reversed = deliveries.findReversedAmong(page.stream().map(Delivery::getId).toList());
        }
        return new Billing(billed, reversed);
    }

    private record Billing(Map<UUID, BigDecimal> billedByLine, Set<UUID> reversedDeliveries) {

        BigDecimal billed(DeliveryLine line) {
            return billedByLine.getOrDefault(line.getId(), BigDecimal.ZERO);
        }

        /** Mirrors {@code INVOICE_BY_STATUS_SQL}: a reversed delivery and its reversal are never billable. */
        InvoiceStatus statusOf(Delivery delivery) {
            if (reversedDeliveries.contains(delivery.getId()) || delivery.getReversalOfId() != null) {
                return InvoiceStatus.NOT_BILLABLE;
            }
            boolean any = false;
            boolean complete = true;
            for (DeliveryLine line : delivery.getLines()) {
                BigDecimal billed = billed(line);
                any |= billed.signum() > 0;
                complete &= billed.compareTo(line.getQuantity()) >= 0;
            }
            return !any ? InvoiceStatus.NOT_INVOICED
                    : complete ? InvoiceStatus.INVOICED : InvoiceStatus.PARTIALLY_INVOICED;
        }
    }

    private static DeliveryResponse toResponse(Delivery delivery, SalesLabels.Labels names, Billing billing) {
        List<DeliveryLineResponse> lines = delivery.getLines().stream()
                .map(line -> toResponse(line, names, billing.billed(line))).toList();
        CustomerSummary customer = names.customer(delivery.getCustomerId());
        return new DeliveryResponse(delivery.getId(), delivery.getOrganizationId(),
                delivery.getLocationId(), names.location(delivery.getLocationId()).code(),
                delivery.getOrgUnitId(), delivery.getCustomerId(), customer.code(), customer.name(),
                names.deliveryPoint(delivery.getCustomerId()),
                delivery.getSalesOrderId(), delivery.getDeliveryNo(), delivery.getReversalOfId(),
                delivery.getOccurredAt(), delivery.getMemo(), delivery.getCreatedAt(), delivery.getCreatedBy(),
                billing.statusOf(delivery), lines);
    }

    private static DeliveryLineResponse toResponse(DeliveryLine line, SalesLabels.Labels names, BigDecimal billed) {
        ProductSummary product = names.product(line.getProductId());
        return new DeliveryLineResponse(line.getId(), line.getSalesOrderLineId(), line.getLineNo(),
                line.getProductId(), product.code(), product.name(), line.getUomId(),
                names.uom(line.getUomId()).code(), names.baseUom(line.getProductId()).id(),
                names.baseUom(line.getProductId()).code(), resolvedBatchId(line), line.getQuantity(), billed,
                line.getUnitCost());
    }

    private static UUID resolvedBatchId(DeliveryLine line) {
        return DeliveryLine.NIL_BATCH.equals(line.getBatchId()) ? null : line.getBatchId();
    }
}
