package com.oakebase.sales.internal.service;

import com.oakebase.accounting.api.command.JournalCommand;
import com.oakebase.accounting.api.command.JournalLineCommand;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.inventory.api.command.ConsumeReservationCommand;
import com.oakebase.inventory.api.command.PostMovementCommand;
import com.oakebase.inventory.api.command.ReservationService;
import com.oakebase.inventory.api.command.ReserveStockCommand;
import com.oakebase.inventory.api.command.StockLedger;
import com.oakebase.inventory.api.query.ReservationQuery;
import com.oakebase.inventory.api.type.MovementType;
import com.oakebase.inventory.api.type.ReservationStatus;
import com.oakebase.inventory.api.view.StockMovementView;
import com.oakebase.inventory.api.view.StockReservationView;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.sequence.SequenceRef;
import com.oakebase.platform.api.sequence.SequenceService;
import com.oakebase.sales.internal.domain.Delivery;
import com.oakebase.sales.internal.domain.DeliveryLine;
import com.oakebase.sales.internal.domain.SalesOrder;
import com.oakebase.sales.internal.domain.SalesOrderLine;
import com.oakebase.sales.internal.permission.SalesPermission;
import com.oakebase.sales.internal.persistence.DeliveryRepository;
import com.oakebase.sales.internal.persistence.SalesInvoiceLineRepository;
import com.oakebase.sales.internal.service.command.DeliveryLineCommand;
import com.oakebase.sales.internal.service.command.RecordDeliveryCommand;
import com.oakebase.sales.internal.web.response.DeliveryLineResponse;
import com.oakebase.sales.internal.web.response.DeliveryResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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
 * <p>{@code SalesPermission.SELL} is checked at the order's own warehouse (mirrors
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
    private static final int MONEY_SCALE = 4;

    private final DeliveryRepository deliveries;
    private final SalesOrderService salesOrders;
    private final ReservationQuery reservationQuery;
    private final ReservationService reservationService;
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

    DeliveryService(DeliveryRepository deliveries, SalesOrderService salesOrders,
                    ReservationQuery reservationQuery, ReservationService reservationService,
                    StockLedger stockLedger, PostingService posting, LedgerQuery ledger,
                    SalesRequiredAccounts requiredAccounts, SalesInvoiceLineRepository invoiceLines,
                    SequenceService sequences, AuthorizationService authorization, AuditLog audit,
                    IdempotencyGuard idempotency, SalesMetrics metrics) {
        this.deliveries = deliveries;
        this.salesOrders = salesOrders;
        this.reservationQuery = reservationQuery;
        this.reservationService = reservationService;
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
     *  order (created moments earlier in the same transaction) directly. */
    Delivery doDeliver(SalesOrder order, RecordDeliveryCommand command) {
        List<SalesOrder.DeliveryLine> requested = command.lines().stream()
                .map(l -> new SalesOrder.DeliveryLine(l.salesOrderLineId(), l.quantity()))
                .toList();
        // Validated and applied against the locked order before anything is written — an
        // OVER_DELIVERY must leave no Delivery, no stock movement and no journal entry behind.
        order.recordDelivery(requested);
        salesOrders.save(order);

        String deliveryNo = sequences.next(SequenceRef.of(order.getOrganizationId(), "DELIVERY", "DLV-"));
        Delivery delivery = Delivery.open(order.getOrganizationId(), order.getBranchId(),
                order.getWarehouseId(), order.getCustomerId(), order.getId(), deliveryNo,
                command.occurredAt(), command.memo(), authorization.current().id());
        delivery = deliveries.saveAndFlush(delivery);

        // Merged by salesOrderLineId before consuming — module-auditor, live: iterating
        // command.lines() unmerged called consumeAgainstReservations twice for one order line named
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
        for (Map.Entry<UUID, BigDecimal> entry : mergedLines.entrySet()) {
            SalesOrderLine orderLine = requireLine(order, entry.getKey());
            consumeAgainstReservations(delivery, order, orderLine, entry.getValue());
        }
        delivery = deliveries.saveAndFlush(delivery);

        postCogsJournalEntry(delivery);
        metrics.documentPosted("delivery");
        return delivery;
    }

    private DeliveryResponse doDeliver(RecordDeliveryCommand command) {
        SalesOrder order = salesOrders.lockForDelivery(command.salesOrderId());
        // Confirmed visible (404, not 403 — rule 16) before anything about this order — including
        // whether it belongs to the caller's own warehouse's organization — is revealed. Without
        // this, a caller holding SELL at their own warehouse could probe any sales order id and
        // learn from a plain 403 that it exists in some other organization — the exact oracle rule
        // 16 forbids, mirrored from GoodsReceiptService.doReceive's identical check.
        if (!authorization.has(SalesPermission.READ, ScopeRef.organization(order.getOrganizationId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", command.salesOrderId(),
                    Map.of("permission", SalesPermission.READ.code(),
                            "scopeType", "ORGANIZATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(SALES_ORDER_NOT_FOUND, "sales order", command.salesOrderId());
        }
        authorization.require(SalesPermission.SELL, ScopeRef.warehouse(order.getWarehouseId()));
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
        authorization.require(SalesPermission.SELL, ScopeRef.warehouse(original.getWarehouseId()));
        if (deliveries.existsByReversalOfId(id)) {
            throw alreadyReversed(original);
        }
        // A line already billed on a sales invoice must not be reversible — doing so would receive
        // the stock back in and give the SalesOrder its capacity back while the invoice's own
        // Dr AR / Cr Sales Revenue entry keeps standing, leaving AR and revenue permanently
        // overstated for goods that no longer left the warehouse. Correcting an invoiced delivery is
        // a manual adjusting entry, not this — mirrors GoodsReceiptService.doReverse's identical
        // guard, learning from that history rather than shipping without it this time.
        boolean anyLineInvoiced = original.getLines().stream()
                .anyMatch(line -> invoiceLines.sumQuantityByDeliveryLineId(line.getId()).signum() > 0);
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
            // existsByReversalOfId above is read-then-write with no lock; two concurrent reverses of
            // the same delivery can both pass it. delivery_reversal_once_idx is the database twin —
            // translate the loser's generic constraint violation into DELIVERY_ALREADY_REVERSED,
            // mirroring GoodsReceiptService.doReverse's identical race.
            String message = e.getMostSpecificCause().getMessage();
            if (message != null && message.contains("delivery_reversal_once_idx")) {
                throw alreadyReversed(original);
            }
            throw e;
        }

        for (DeliveryLine line : saved.getLines()) {
            stockLedger.post(new PostMovementCommand(saved.getWarehouseId(), line.getProductId(),
                    resolvedBatchId(line), line.getQuantity(), line.getUnitCost(), MovementType.RECEIPT,
                    "DELIVERY", saved.getId(), saved.getOccurredAt()));
        }

        reReserveGivenBackCapacity(order, saved);

        JournalEntryView originalEntry = ledger.entriesForDocument("DELIVERY", original.getId()).stream()
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "delivery " + original.getDeliveryNo() + " has no journal entry to reverse"));
        posting.reverse(originalEntry.id(), occurredAt);

        metrics.documentPosted("delivery_reversal");
        return toResponse(saved);
    }

    private static DomainException alreadyReversed(Delivery original) {
        return new DomainException(DELIVERY_ALREADY_REVERSED,
                "delivery " + original.getDeliveryNo() + " has already been reversed");
    }

    /** How long a re-reservation raised by a reversal survives — same window and reasoning as
     *  {@code SalesOrderService.RESERVATION_HOLD}, duplicated rather than exposed across services
     *  for one constant. */
    private static final java.time.Duration RESERVATION_HOLD = java.time.Duration.ofDays(7);

    /**
     * Re-reserves the quantity a reversal just gave back, per line, so a later delivery attempt
     * against this order line can actually draw from it — module-auditor, live: without this, the
     * documented correction path ("reverse a mis-keyed delivery, then deliver correctly") 500'd,
     * because {@code order.recordReversal} restores the aggregate's own {@code remaining()}
     * capacity but nothing ever restored the reservation {@link #consumeAgainstReservations} needs
     * to actually fulfil it.
     *
     * <p>Skips a line that already has an {@code ACTIVE} reservation on it — {@link ReservationService
     * #reserve} refuses a second one for the same {@code (sourceDocType, sourceDocId,
     * sourceDocLineId)} triple ({@code INVENTORY.RESERVATION_ALREADY_HELD}), and that only happens
     * when the delivery being reversed was partial, leaving a genuine, still-untouched leftover
     * hold on the line. That leftover already covers part of the line's own remaining capacity;
     * any further shortfall surfaces as {@code DELIVERY_RESERVATION_INSUFFICIENT} — a clean 409 —
     * on the next delivery attempt, not silently under-covered here.
     *
     * <p>Best-effort by design: the reversal itself (the stock physically posted back, the
     * capacity restored on the order) is the correctness-critical half and must always succeed;
     * re-reserving is a convenience that lets the very next delivery attempt go through smoothly.
     * If reserving a pinned batch fails for a reason only inventory can raise (the batch expired or
     * was blocked between the original delivery and this reversal, or on-hand somehow doesn't cover
     * it), that failure is swallowed here rather than rolling back an otherwise-correct reversal —
     * the same uncovered-shortfall 409 above is what the caller sees on their next delivery attempt.
     */
    private void reReserveGivenBackCapacity(SalesOrder order, Delivery mirror) {
        List<StockReservationView> existing = reservationQuery.findBySourceDoc("SALES_ORDER", order.getId());
        Instant expiresAt = Instant.now().plus(RESERVATION_HOLD);
        for (DeliveryLine line : mirror.getLines()) {
            boolean alreadyHeld = existing.stream()
                    .anyMatch(r -> line.getSalesOrderLineId().equals(r.sourceDocLineId())
                            && r.status() == ReservationStatus.ACTIVE);
            if (alreadyHeld) {
                continue;
            }
            try {
                reservationService.reserve(new ReserveStockCommand(mirror.getWarehouseId(),
                        line.getProductId(), resolvedBatchId(line), line.getQuantity(), "SALES_ORDER",
                        order.getId(), line.getSalesOrderLineId(), expiresAt));
            } catch (DomainException e) {
                log.warn("could not re-reserve {} of product {} for sales order line {} after "
                                + "reversing delivery {} — the next delivery attempt against this "
                                + "line may fall short and report DELIVERY_RESERVATION_INSUFFICIENT",
                        line.getQuantity(), line.getProductId(), line.getSalesOrderLineId(),
                        mirror.getReversalOfId(), e);
            }
        }
    }

    /**
     * Draws {@code requestedQuantity} out of every {@code ACTIVE} reservation this order line
     * holds, oldest (lowest id — reservation/FEFO creation order) first, until covered — a single
     * requested quantity may need more than one {@code DeliveryLine} when {@link ReservationService
     * #reserve} itself split the hold across more than one batch at confirm time.
     */
    private void consumeAgainstReservations(Delivery delivery, SalesOrder order, SalesOrderLine orderLine,
                                            BigDecimal requestedQuantity) {
        List<StockReservationView> active = reservationQuery
                .findBySourceDoc("SALES_ORDER", order.getId()).stream()
                .filter(r -> orderLine.getId().equals(r.sourceDocLineId()))
                .filter(r -> r.status() == ReservationStatus.ACTIVE)
                .sorted(Comparator.comparing(StockReservationView::id))
                .toList();

        BigDecimal remaining = requestedQuantity;
        for (StockReservationView reservation : active) {
            if (remaining.signum() <= 0) {
                break;
            }
            BigDecimal toConsume = remaining.min(reservation.remaining());
            if (toConsume.signum() <= 0) {
                continue;
            }
            StockMovementView movement = reservationService.consume(reservation.id(),
                    new ConsumeReservationCommand(toConsume, "DELIVERY", delivery.getId(),
                            delivery.getOccurredAt()));
            delivery.addLine(orderLine.getId(), orderLine.getProductId(), orderLine.getUomId(),
                    movement.batchId(), movement.quantity().abs(), movement.unitCost());
            remaining = remaining.subtract(toConsume);
        }
        if (remaining.signum() > 0) {
            // order.recordDelivery already validated requestedQuantity against the order line's own
            // remaining capacity, so this is always a reservation shortfall, not a bad request —
            // reachable today (module-auditor, live) when a delivery was reversed and only partially
            // re-reserved: doReverse re-reserves a line only when nothing else on it is ACTIVE,
            // so a line with a genuine partial leftover hold can still fall short here on a later
            // delivery. A named 409, never the raw 500 an IllegalStateException used to surface —
            // this is a business state, not a defect.
            throw new DomainException(DELIVERY_RESERVATION_INSUFFICIENT,
                    "sales order line " + orderLine.getId() + " has insufficient active reservation "
                            + "to cover a delivery of " + requestedQuantity + " (" + remaining
                            + " uncovered) — request a smaller quantity, or raise a new order for the "
                            + "remainder",
                    Map.of("salesOrderLineId", orderLine.getId(), "requested", requestedQuantity,
                            "uncovered", remaining));
        }
    }

    // ---------------------------------------------------------------- queries

    public DeliveryResponse getById(UUID id) {
        return toResponse(requireReadable(id));
    }

    // ---------------------------------------------------------------- helpers

    /** Dr COGS / Cr Inventory, one entry per delivery, at the cost each consumed reservation's own
     *  batch/moving-average actually carried (spec §9.6, sales side). */
    private void postCogsJournalEntry(Delivery delivery) {
        UUID cogsAccount = requiredAccounts.require(delivery.getOrganizationId(), AccountRole.COGS);
        UUID inventoryAccount = requiredAccounts.require(delivery.getOrganizationId(), AccountRole.INVENTORY);

        BigDecimal total = delivery.getLines().stream()
                .map(line -> line.getQuantity().multiply(line.getUnitCost())
                        .setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<JournalLineCommand> lines = List.of(
                new JournalLineCommand(cogsAccount, total, BigDecimal.ZERO, null, null, null,
                        null, null, "Delivery " + delivery.getDeliveryNo()),
                new JournalLineCommand(inventoryAccount, BigDecimal.ZERO, total, null, null, null,
                        null, null, "Delivery " + delivery.getDeliveryNo()));

        posting.post(new JournalCommand(delivery.getOrganizationId(), delivery.getBranchId(),
                delivery.getOccurredAt(), "DELIVERY", delivery.getId(),
                "Delivery " + delivery.getDeliveryNo(), lines));
    }

    private static SalesOrderLine requireLine(SalesOrder order, UUID lineId) {
        return order.getLines().stream().filter(l -> l.getId().equals(lineId)).findFirst()
                .orElseThrow(() -> DomainException.notFound(SALES_ORDER_LINE_NOT_FOUND, "sales order line", lineId));
    }

    /** Same READ-then-404 shape as {@code SalesOrderService.requireReadable}: confirmed to exist
     *  only once the caller is known to hold {@code SALES.READ} on this delivery's organization, so
     *  an out-of-scope id and a nonexistent one are indistinguishable (rule 16). */
    private Delivery requireReadable(UUID id) {
        Delivery delivery = deliveries.findById(id)
                .orElseThrow(() -> DomainException.notFound(DELIVERY_NOT_FOUND, "delivery", id));
        if (!authorization.has(SalesPermission.READ, ScopeRef.organization(delivery.getOrganizationId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", id,
                    Map.of("permission", SalesPermission.READ.code(),
                            "scopeType", "ORGANIZATION",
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
    static DeliveryResponse toResponse(Delivery delivery) {
        List<DeliveryLineResponse> lines = delivery.getLines().stream()
                .map(DeliveryService::toResponse).toList();
        return new DeliveryResponse(delivery.getId(), delivery.getOrganizationId(),
                delivery.getBranchId(), delivery.getWarehouseId(), delivery.getCustomerId(),
                delivery.getSalesOrderId(), delivery.getDeliveryNo(), delivery.getReversalOfId(),
                delivery.getOccurredAt(), delivery.getMemo(), delivery.getCreatedAt(), lines);
    }

    private static DeliveryLineResponse toResponse(DeliveryLine line) {
        return new DeliveryLineResponse(line.getId(), line.getSalesOrderLineId(), line.getLineNo(),
                line.getProductId(), line.getUomId(), resolvedBatchId(line), line.getQuantity(),
                line.getUnitCost());
    }

    private static UUID resolvedBatchId(DeliveryLine line) {
        return DeliveryLine.NIL_BATCH.equals(line.getBatchId()) ? null : line.getBatchId();
    }
}
