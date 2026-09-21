package com.oakebase.sales.internal.service;

import com.oakebase.accounting.api.command.JournalCommand;
import com.oakebase.accounting.api.command.JournalLineCommand;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.inventory.api.command.ConsumeReservationCommand;
import com.oakebase.inventory.api.command.ReservationService;
import com.oakebase.inventory.api.query.ReservationQuery;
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
import com.oakebase.sales.internal.service.command.DeliveryLineCommand;
import com.oakebase.sales.internal.service.command.RecordDeliveryCommand;
import com.oakebase.sales.internal.web.response.DeliveryLineResponse;
import com.oakebase.sales.internal.web.response.DeliveryResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.oakebase.sales.internal.error.SalesError.DELIVERY_NOT_FOUND;
import static com.oakebase.sales.internal.error.SalesError.SALES_ORDER_LINE_NOT_FOUND;
import static com.oakebase.sales.internal.error.SalesError.SALES_ORDER_NOT_FOUND;

/**
 * The transaction boundary for {@link Delivery} — one command, one transaction, spanning three
 * modules by necessity (rule 5): lock the {@link SalesOrder}, draw down its reservation(s), post
 * {@code Dr COGS / Cr Inventory} at the cost the stock ledger itself returns for each issue.
 *
 * <p>{@code SalesPermission.SELL} is checked at the order's own warehouse (mirrors
 * {@code purchasing.RECEIVE}'s reasoning) — {@link SalesOrderService#lockForDelivery} already
 * confirms the caller can see the order at all (404, not 403 — rule 16) before this checks the
 * action permission, the same READ-then-action shape every service in this module shares.
 */
@Service
@Transactional(readOnly = true)
public class DeliveryService {

    private static final int MONEY_SCALE = 4;

    private final DeliveryRepository deliveries;
    private final SalesOrderService salesOrders;
    private final ReservationQuery reservationQuery;
    private final ReservationService reservationService;
    private final PostingService posting;
    private final SalesRequiredAccounts requiredAccounts;
    private final SequenceService sequences;
    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final IdempotencyGuard idempotency;
    private final SalesMetrics metrics;

    DeliveryService(DeliveryRepository deliveries, SalesOrderService salesOrders,
                    ReservationQuery reservationQuery, ReservationService reservationService,
                    PostingService posting, SalesRequiredAccounts requiredAccounts,
                    SequenceService sequences, AuthorizationService authorization, AuditLog audit,
                    IdempotencyGuard idempotency, SalesMetrics metrics) {
        this.deliveries = deliveries;
        this.salesOrders = salesOrders;
        this.reservationQuery = reservationQuery;
        this.reservationService = reservationService;
        this.posting = posting;
        this.requiredAccounts = requiredAccounts;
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

        for (DeliveryLineCommand line : command.lines()) {
            SalesOrderLine orderLine = requireLine(order, line.salesOrderLineId());
            consumeAgainstReservations(delivery, order, orderLine, line.quantity());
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
            // remaining capacity — reaching here means the reservation(s) taken at confirm() don't
            // cover what was validated, which is a data inconsistency, not a caller error.
            throw new IllegalStateException("sales order line " + orderLine.getId()
                    + " has insufficient active reservation to cover a validated delivery of "
                    + requestedQuantity + " (" + remaining + " uncovered)");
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

    private static DeliveryResponse toResponse(Delivery delivery) {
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
