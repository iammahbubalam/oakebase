package com.oakebase.sales.internal.service;

import com.oakebase.accounting.api.query.CustomerExposureQuery;
import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.catalog.api.query.UomConverter;
import com.oakebase.catalog.api.view.ConvertedLine;
import com.oakebase.customer.api.query.CreditPolicyQuery;
import com.oakebase.inventory.api.command.ReservationService;
import com.oakebase.inventory.api.command.ReserveStockCommand;
import com.oakebase.inventory.api.query.ReservationQuery;
import com.oakebase.inventory.api.type.ReservationStatus;
import com.oakebase.inventory.api.view.StockReservationView;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.sequence.SequenceRef;
import com.oakebase.platform.api.sequence.SequenceService;
import com.oakebase.sales.api.type.SalesOrderStatus;
import com.oakebase.sales.internal.domain.SalesOrder;
import com.oakebase.sales.internal.domain.SalesOrderLine;
import com.oakebase.sales.internal.domain.SalesOrderLineSpec;
import com.oakebase.sales.internal.permission.SalesPermission;
import com.oakebase.sales.internal.persistence.SalesOrderRepository;
import com.oakebase.sales.internal.service.command.CreateSalesOrderCommand;
import com.oakebase.sales.internal.service.command.SalesOrderLineCommand;
import com.oakebase.sales.internal.web.response.SalesOrderLineResponse;
import com.oakebase.sales.internal.web.response.SalesOrderResponse;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.oakebase.sales.internal.error.SalesError.CREDIT_LIMIT_EXCEEDED;
import static com.oakebase.sales.internal.error.SalesError.SALES_ORDER_NOT_FOUND;

/**
 * The transaction boundary for {@link SalesOrder} — the only aggregate in this module with a
 * draft/confirm lifecycle (plan 14's "Why", direct mirror of {@code purchasing.PurchaseOrderService}).
 * Every mutating command loads the order via {@link SalesOrderRepository#findForUpdate} uniformly.
 *
 * <p>{@link #confirm} is the one synchronous checkpoint (rule 2): credit check against
 * {@code customer.CreditPolicyQuery}/{@code accounting.CustomerExposureQuery}, then stock
 * reservation via {@code inventory.ReservationService}, in the same transaction as the status
 * transition. {@code QuickSaleService} calls {@link #doCreate}/{@link #doConfirm} directly (not
 * through the {@code IdempotencyGuard}-wrapped public methods — it owns one idempotency key for the
 * whole orchestration) immediately after each other, in one transaction — there is no separate
 * "instant" code path here, only a different caller.
 */
@Service
@Transactional(readOnly = true)
public class SalesOrderService {

    private final SalesOrderRepository orders;
    private final SalesValidation validation;
    private final ProductQuery products;
    private final UomConverter uomConverter;
    private final CreditPolicyQuery creditPolicy;
    private final CustomerExposureQuery customerExposure;
    private final ReservationService reservations;
    private final ReservationQuery reservationQuery;
    private final SequenceService sequences;
    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final IdempotencyGuard idempotency;
    private final SalesMetrics metrics;

    SalesOrderService(SalesOrderRepository orders, SalesValidation validation, ProductQuery products,
                      UomConverter uomConverter, CreditPolicyQuery creditPolicy,
                      CustomerExposureQuery customerExposure, ReservationService reservations,
                      ReservationQuery reservationQuery, SequenceService sequences,
                      AuthorizationService authorization, AuditLog audit,
                      IdempotencyGuard idempotency, SalesMetrics metrics) {
        this.orders = orders;
        this.validation = validation;
        this.products = products;
        this.uomConverter = uomConverter;
        this.creditPolicy = creditPolicy;
        this.customerExposure = customerExposure;
        this.reservations = reservations;
        this.reservationQuery = reservationQuery;
        this.sequences = sequences;
        this.authorization = authorization;
        this.audit = audit;
        this.idempotency = idempotency;
        this.metrics = metrics;
    }

    // ---------------------------------------------------------------- commands

    @Transactional
    public IdempotentResult<SalesOrderResponse> create(String idempotencyKey,
                                                        CreateSalesOrderCommand command) {
        return idempotency.execute("sales.salesOrder.create", scopedKey(idempotencyKey),
                command, 201, SalesOrderResponse.class, () -> toResponse(doCreate(command)));
    }

    /** Package-visible for {@code QuickSaleService} — builds and saves, no journal/inventory
     *  posting of its own (this aggregate never posts anything by itself; {@link #doConfirm} is
     *  where the one side effect — reservation — happens). */
    SalesOrder doCreate(CreateSalesOrderCommand command) {
        authorization.require(SalesPermission.SELL, ScopeRef.warehouse(command.warehouseId()));
        validation.requireActiveWarehouseInOrg(command.warehouseId(), command.organizationId());
        validation.requireActiveBranchInOrg(command.branchId(), command.organizationId());
        validation.requireActiveCustomerInOrg(command.customerId(), command.organizationId());

        List<SalesOrderLineSpec> specs = new ArrayList<>();
        for (SalesOrderLineCommand line : command.lines()) {
            validation.requireActiveProductInOrg(line.productId(), command.organizationId());
            UUID baseUom = products.baseUomOf(line.productId())
                    .orElseThrow(() -> new IllegalStateException(
                            "product " + line.productId() + " has no base unit"));
            ConvertedLine converted = uomConverter.convert(line.productId(), line.quantity(),
                    line.unitPrice(), line.uomId(), baseUom);
            specs.add(new SalesOrderLineSpec(line.productId(), line.uomId(),
                    converted.quantity(), converted.unitCost()));
        }

        String orderNo = sequences.next(SequenceRef.of(command.organizationId(), "SALES_ORDER", "SO-"));
        SalesOrder order = SalesOrder.record(command.organizationId(), command.branchId(),
                command.warehouseId(), command.customerId(), command.sourceTemplateId(), orderNo,
                command.occurredAt(), command.memo(), specs);
        SalesOrder saved = orders.saveAndFlush(order);
        metrics.documentPosted("sales_order");
        return saved;
    }

    @Transactional
    public IdempotentResult<SalesOrderResponse> confirm(String idempotencyKey, UUID id) {
        return idempotency.execute("sales.salesOrder.confirm", scopedKey(idempotencyKey),
                id, 200, SalesOrderResponse.class,
                () -> toResponse(doConfirm(requireLockedForWarehouseAction(id, SalesPermission.SELL))));
    }

    /** How long a confirmed order's stock hold survives before {@code ReservationExpirySweeper}
     *  reclaims it. Relative to real time, not {@code order.occurredAt()} — a reservation is a
     *  physical, operational hold starting the moment it's actually taken, not a historical ledger
     *  fact; a backdated {@code occurredAt} (a staged order entered a day late) would otherwise put
     *  {@code expiresAt} in the past immediately, failing every confirm with
     *  {@code RESERVATION_EXPIRES_AT_NOT_FUTURE}. Seven days covers this module's real staged-order
     *  case (institutional orders delivered progressively over the following days per plan 14's own
     *  "Why") without being unbounded; a quick sale delivers within the same transaction regardless,
     *  so this window is never actually exercised on that path. */
    private static final java.time.Duration RESERVATION_HOLD = java.time.Duration.ofDays(7);

    /** Package-visible for {@code QuickSaleService} — takes the already-locked order (created and
     *  flushed moments earlier in the same transaction) directly, skipping a redundant re-lock. */
    SalesOrder doConfirm(SalesOrder order) {
        requireWithinCreditLimit(order);
        order.confirm();
        Instant expiresAt = Instant.now().plus(RESERVATION_HOLD);
        for (SalesOrderLine line : order.getLines()) {
            reservations.reserve(new ReserveStockCommand(order.getWarehouseId(), line.getProductId(),
                    null, line.getOrderedQuantity(), "SALES_ORDER", order.getId(), line.getId(),
                    expiresAt));
        }
        orders.flush();
        return order;
    }

    /** Every status a customer's other orders can be in and still represent real, uninvoiced
     *  commitment — {@code DRAFT} has reserved nothing yet; {@code CLOSED}/{@code CANCELLED} have
     *  no remaining commitment (whatever was actually invoiced already moved to posted AR). */
    private static final List<SalesOrderStatus> OPEN_STATUSES = List.of(
            SalesOrderStatus.CONFIRMED, SalesOrderStatus.PARTIALLY_DELIVERED, SalesOrderStatus.DELIVERED);

    /**
     * Compares the customer's credit limit against posted AR <strong>plus</strong> the uninvoiced
     * value of every other order of theirs still open ({@code CONFIRMED}/{@code PARTIALLY_DELIVERED}/
     * {@code DELIVERED}) — not posted AR alone. {@code outstandingReceivable} only ever sees invoiced
     * amounts; a confirmed order has already committed real stock and real intent to bill regardless
     * of how much of it has been delivered or invoiced yet, so leaving any of that out let a customer
     * split one over-limit order into several under-limit ones (module-auditor, live: two 700 orders
     * both confirmed against a 1000 limit), or run up an unbounded delivered-but-unbilled balance on
     * a single order once it left the {@code CONFIRMED}/{@code PARTIALLY_DELIVERED} status list
     * entirely by being fully delivered (module-auditor, second pass, live: one order fully delivered
     * and left uninvoiced, a second 700 order confirmed on top, both against a 1000 limit). Basing
     * the per-order figure on {@code ordered - invoiced} rather than {@code ordered - delivered}
     * closes both at once — a line's delivery status no longer matters, only whether it has been
     * billed.
     *
     * <p><strong>Known, accepted gap, not fixed here:</strong> this check reads live with no lock
     * across the customer's other orders (only the one order being confirmed is row-locked), so two
     * concurrent {@code confirm} calls for the same customer can both read the same pre-write
     * exposure and both pass — the identical class of race plan 13's own payment allocation was
     * eventually proven to be serialized by a different lock already in the call path, not by a
     * dedicated one. No such incidental serialization exists here; closing it for real needs a
     * customer-level lock this slice does not add.
     */
    private void requireWithinCreditLimit(SalesOrder order) {
        Optional<BigDecimal> limit = creditPolicy.creditLimitOf(order.getCustomerId());
        if (limit.isEmpty()) {
            return; // no limit configured -> unlimited credit, confirmed with the human (plan 14)
        }
        BigDecimal outstanding = customerExposure.outstandingReceivable(order.getOrganizationId(),
                order.getCustomerId());
        BigDecimal orderedElsewhere = orders.sumOrderedValueForOtherOrders(
                order.getCustomerId(), order.getId(), OPEN_STATUSES);
        BigDecimal invoicedElsewhere = orders.sumInvoicedValueForOtherOrders(
                order.getCustomerId(), order.getId(), OPEN_STATUSES);
        BigDecimal committedElsewhere = orderedElsewhere.subtract(invoicedElsewhere);
        BigDecimal projected = outstanding.add(committedElsewhere).add(order.total());
        if (projected.compareTo(limit.get()) > 0) {
            throw DomainException.conflict(CREDIT_LIMIT_EXCEEDED,
                    "confirming order " + order.getOrderNo() + " would take customer "
                            + order.getCustomerId() + "'s outstanding receivable to " + projected
                            + ", past their credit limit of " + limit.get(),
                    Map.of("outstanding", outstanding, "committedElsewhere", committedElsewhere,
                            "orderTotal", order.total(), "creditLimit", limit.get()));
        }
    }

    @Transactional
    public IdempotentResult<SalesOrderResponse> cancel(String idempotencyKey, UUID id) {
        return idempotency.execute("sales.salesOrder.cancel", scopedKey(idempotencyKey),
                id, 200, SalesOrderResponse.class, () -> {
                    SalesOrder order = requireLockedForOrgAction(id, SalesPermission.MANAGE);
                    order.cancel();
                    releaseActiveReservations(order.getId());
                    orders.flush();
                    return toResponse(order);
                });
    }

    @Transactional
    public IdempotentResult<SalesOrderResponse> close(String idempotencyKey, UUID id) {
        return idempotency.execute("sales.salesOrder.close", scopedKey(idempotencyKey),
                id, 200, SalesOrderResponse.class, () -> {
                    SalesOrder order = requireLockedForOrgAction(id, SalesPermission.MANAGE);
                    order.close();
                    releaseActiveReservations(order.getId());
                    orders.flush();
                    return toResponse(order);
                });
    }

    /**
     * Gives back every still-{@code ACTIVE} reservation this order holds — module-auditor, live: a
     * cancelled {@code CONFIRMED} order's hold otherwise survives untouched for the full 7-day
     * {@link #RESERVATION_HOLD} window, making stock nobody will ever collect unsellable to anyone
     * else in the meantime. {@link ReservationService#release} is a no-op only on a reservation
     * already {@code RELEASED}/{@code EXPIRED} — a {@code CONSUMED} one throws {@code
     * RESERVATION_NOT_ACTIVE} (its own javadoc; module-auditor found this comment previously claimed
     * otherwise). Safe here only because of the {@code status() == ACTIVE} filter below — this never
     * calls {@code release} on anything {@code CONSUMED} in the first place, so {@code cancel}'s
     * nothing-reserved-yet case (a {@code DRAFT} order) and {@code close}'s partially-consumed-
     * remainder case both just release whatever is still {@code ACTIVE}, with no branch needed.
     */
    private void releaseActiveReservations(UUID orderId) {
        for (StockReservationView reservation : reservationQuery.findBySourceDoc("SALES_ORDER", orderId)) {
            if (reservation.status() == ReservationStatus.ACTIVE) {
                reservations.release(reservation.id());
            }
        }
    }

    // ---------------------------------------------------------------- queries

    public SalesOrderResponse getById(UUID id) {
        return toResponse(requireReadable(id));
    }

    private static final Instant NO_CURSOR_OCCURRED_AT = Instant.parse("9999-12-31T23:59:59.999999Z");
    private static final UUID NO_CURSOR_ID = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");

    @Transactional(readOnly = true)
    public SalesOrderPage listFor(UUID organizationId, SalesOrderStatus status,
                                  Instant cursorOccurredAt, UUID cursorId, int limit) {
        if (!authorization.has(SalesPermission.READ, ScopeRef.organization(organizationId))) {
            return new SalesOrderPage(List.of(), null, null);
        }
        int capped = Math.clamp(limit, 1, 200);
        Limit fetchLimit = Limit.of(capped + 1);
        Instant effectiveCursorOccurredAt = cursorOccurredAt != null ? cursorOccurredAt : NO_CURSOR_OCCURRED_AT;
        UUID effectiveCursorId = cursorId != null ? cursorId : NO_CURSOR_ID;
        List<Object[]> idPage = status == null
                ? orders.findIdPageByOrganizationId(organizationId, effectiveCursorOccurredAt,
                        effectiveCursorId, fetchLimit)
                : orders.findIdPageByOrganizationIdAndStatus(organizationId, status,
                        effectiveCursorOccurredAt, effectiveCursorId, fetchLimit);

        boolean hasMore = idPage.size() > capped;
        List<Object[]> page = hasMore ? idPage.subList(0, capped) : idPage;
        if (page.isEmpty()) {
            return new SalesOrderPage(List.of(), null, null);
        }

        List<UUID> orderedIds = page.stream().map(row -> (UUID) row[0]).toList();
        Map<UUID, SalesOrder> byId = new LinkedHashMap<>();
        orders.findAllWithLinesByIdIn(orderedIds).forEach(o -> byId.put(o.getId(), o));
        List<SalesOrderResponse> entries = orderedIds.stream()
                .map(byId::get)
                .map(SalesOrderService::toResponse)
                .toList();

        if (!hasMore) {
            return new SalesOrderPage(entries, null, null);
        }
        Object[] lastRow = page.get(page.size() - 1);
        return new SalesOrderPage(entries, (Instant) lastRow[1], orderedIds.get(orderedIds.size() - 1));
    }

    public record SalesOrderPage(List<SalesOrderResponse> entries,
                                 Instant nextCursorOccurredAt, UUID nextCursorId) {
    }

    // ---------------------------------------------------------------- helpers

    /** For {@code DeliveryService} — locks and returns the order. Deliberately unguarded: no
     *  visibility check happens here, so the caller must confirm READ itself before revealing
     *  anything this returns (rule 16) — module-auditor: an earlier version of this javadoc claimed
     *  the opposite, that the check already happened here, which it never did. */
    SalesOrder lockForDelivery(UUID id) {
        return orders.findForUpdate(id)
                .orElseThrow(() -> DomainException.notFound(SALES_ORDER_NOT_FOUND, "sales order", id));
    }

    /** {@code saveAndFlush}, not {@code save} — mirrors {@code PurchaseOrderService.save}'s own
     *  reasoning: {@code DeliveryService} calls this mid-transaction, before posting stock movements
     *  and a journal entry that don't touch this row and so would never auto-flush on their own. */
    void save(SalesOrder order) {
        orders.saveAndFlush(order);
    }

    private SalesOrder requireReadable(UUID id) {
        SalesOrder order = orders.findById(id)
                .orElseThrow(() -> DomainException.notFound(SALES_ORDER_NOT_FOUND, "sales order", id));
        if (!authorization.has(SalesPermission.READ, ScopeRef.organization(order.getOrganizationId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", id,
                    Map.of("permission", SalesPermission.READ.code(),
                            "scopeType", "ORGANIZATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(SALES_ORDER_NOT_FOUND, "sales order", id);
        }
        return order;
    }

    /** Loads and locks (every write here goes through one of these two methods, so "the order row
     *  is locked for the whole operation" stays a single rule rather than something to remember per
     *  transition). Checks READ first (404, not 403 — rule 16), then {@code action} — this variant
     *  for the {@code ORGANIZATION}-scoped actions ({@code MANAGE}). */
    private SalesOrder requireLockedForOrgAction(UUID id, SalesPermission action) {
        SalesOrder order = lockOrThrow(id);
        requireReadVisible(order, id);
        authorization.require(action, ScopeRef.organization(order.getOrganizationId()));
        return order;
    }

    /** Same shape as {@link #requireLockedForOrgAction}, for {@code SELL} — checked at the order's
     *  own {@code warehouseId}, not the organization (the permission's own javadoc). */
    private SalesOrder requireLockedForWarehouseAction(UUID id, SalesPermission action) {
        SalesOrder order = lockOrThrow(id);
        requireReadVisible(order, id);
        authorization.require(action, ScopeRef.warehouse(order.getWarehouseId()));
        return order;
    }

    private SalesOrder lockOrThrow(UUID id) {
        return orders.findForUpdate(id)
                .orElseThrow(() -> DomainException.notFound(SALES_ORDER_NOT_FOUND, "sales order", id));
    }

    private void requireReadVisible(SalesOrder order, UUID id) {
        if (!authorization.has(SalesPermission.READ, ScopeRef.organization(order.getOrganizationId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", id,
                    Map.of("permission", SalesPermission.READ.code(),
                            "scopeType", "ORGANIZATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(SALES_ORDER_NOT_FOUND, "sales order", id);
        }
    }

    private String scopedKey(String idempotencyKey) {
        return authorization.current().id() + ":" + idempotencyKey;
    }

    /** Package-visible for {@code QuickSaleService} — builds the response DTO for the order it just
     *  created/confirmed, without a separate authorized read (it already holds {@code SELL} on this
     *  order's own warehouse, established at {@link #doCreate}). */
    static SalesOrderResponse toResponse(SalesOrder order) {
        List<SalesOrderLineResponse> lines = order.getLines().stream()
                .map(SalesOrderService::toResponse).toList();
        return new SalesOrderResponse(order.getId(), order.getOrganizationId(), order.getBranchId(),
                order.getWarehouseId(), order.getCustomerId(), order.getSourceTemplateId(),
                order.getOrderNo(), order.getStatus(), order.getOccurredAt(), order.getMemo(),
                order.getVersion(), lines);
    }

    private static SalesOrderLineResponse toResponse(SalesOrderLine line) {
        return new SalesOrderLineResponse(line.getId(), line.getLineNo(), line.getProductId(),
                line.getUomId(), line.getOrderedQuantity(), line.getDeliveredQuantity(),
                line.getUnitPrice());
    }
}
