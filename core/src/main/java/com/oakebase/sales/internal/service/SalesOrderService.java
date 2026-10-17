package com.oakebase.sales.internal.service;

import com.oakebase.accounting.api.query.CustomerExposureQuery;
import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.catalog.api.query.UomConverter;
import com.oakebase.catalog.api.view.ConvertedLine;
import com.oakebase.catalog.api.view.ProductSummary;
import com.oakebase.customer.api.query.CreditPolicyQuery;
import com.oakebase.customer.api.view.CustomerSummary;
import com.oakebase.inventory.api.command.ReservationService;
import com.oakebase.inventory.api.command.ReserveStockCommand;
import com.oakebase.inventory.api.query.ReservationQuery;
import com.oakebase.inventory.api.type.ReservationStatus;
import com.oakebase.inventory.api.view.StockReservationView;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.organization.api.view.LocationView;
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
import com.oakebase.sales.api.type.SalesOrderStatus;
import com.oakebase.sales.internal.domain.DeliverySlot;
import com.oakebase.sales.internal.domain.RecurringOrderTemplate;
import com.oakebase.sales.internal.domain.DeliveryDates;
import com.oakebase.sales.internal.domain.SalesOrder;
import com.oakebase.sales.internal.domain.SalesOrderLine;
import com.oakebase.sales.internal.domain.SalesOrderLineSpec;
import com.oakebase.sales.internal.permission.SalesPermission;
import com.oakebase.sales.internal.persistence.SalesOrderRepository;
import com.oakebase.sales.internal.service.command.CreateSalesOrderCommand;
import com.oakebase.sales.internal.service.command.PriceSalesOrderLineCommand;
import com.oakebase.sales.internal.service.command.SalesOrderLineCommand;
import com.oakebase.sales.internal.web.view.SalesOrderLineResponse;
import com.oakebase.sales.internal.web.view.SalesOrderResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.oakebase.sales.internal.error.SalesError.CREDIT_LIMIT_EXCEEDED;
import static com.oakebase.sales.internal.error.SalesError.QUANTITY_BELOW_BASE_UNIT_PRECISION;
import static com.oakebase.sales.internal.error.SalesError.SALES_ORDER_LINE_NOT_FOUND;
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
    private final SalesPriceBook priceBook;
    private final OrganizationQuery organizations;
    private final SalesMetrics metrics;
    private final SalesLabels labels;
    private final JdbcTemplate jdbc;
    private final SalesListPlaces places;

    SalesOrderService(SalesOrderRepository orders, SalesValidation validation, ProductQuery products,
                      UomConverter uomConverter, CreditPolicyQuery creditPolicy,
                      CustomerExposureQuery customerExposure, ReservationService reservations,
                      ReservationQuery reservationQuery, SequenceService sequences,
                      AuthorizationService authorization, AuditLog audit,
                      IdempotencyGuard idempotency, SalesMetrics metrics, SalesPriceBook priceBook,
                      OrganizationQuery organizations, SalesLabels labels, JdbcTemplate jdbc, SalesListPlaces places) {
        this.places = places;
        this.labels = labels;
        this.jdbc = jdbc;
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
        this.priceBook = priceBook;
        this.organizations = organizations;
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
     *  where the one side effect — reservation — happens). Grabs its own {@code SO-} number. */
    SalesOrder doCreate(CreateSalesOrderCommand command) {
        return doCreate(command, null);
    }

    /**
     * As {@link #doCreate(CreateSalesOrderCommand)}, but takes an already-allocated {@code SO-}
     * number instead of grabbing its own when {@code preAllocatedOrderNo} is non-null.
     *
     * <p>{@code QuickSaleService} uses this — module-auditor, fifth pass, live: quick-sale used to
     * grab each document number at the point in its own chain that document is normally created
     * (order first, then delivery, then invoice, then receipt), interleaved with the stock and
     * fiscal-period locks each step also takes. A standalone staged call always locks its own
     * sequence number before any stock or fiscal-period lock in that one command (a deliver or
     * reverse may lock its order row or delivery lines first — those are never taken by quick-sale
     * ahead of a sequence either); quick-sale's per-step numbering
     * meant its overall lock order for sequence-vs-stock and sequence-vs-period differed from a
     * staged call's own order for those same two resources, and a staged command running
     * concurrently with a quick sale could invert against it — a genuine deadlock, reproduced live
     * both for a staged delivery racing a quick sale and a staged invoice racing one. Pre-allocating
     * every number this orchestration will need, in one series-fixed order, before touching any
     * other lock at all, makes quick-sale's own sequence-then-stock-then-period order agree with
     * every staged command's own order for the same pair, for every pair — see
     * {@code QuickSaleService.doSell}'s own javadoc for the full reasoning.
     */
    SalesOrder doCreate(CreateSalesOrderCommand command, String preAllocatedOrderNo) {
        // The location is the one place a sale names, and the place its stock is drawn from (core plan 23).
        authorization.require(SalesPermission.SELL, ScopeRef.location(command.locationId()));
        LocationView where = validation.requireSellingLocation(command.locationId(), command.organizationId());
        validation.requireActiveCustomerInOrg(command.customerId(), command.organizationId());

        // The day the order is for (core plan 32), judged against the day it was taken in the organization's own calendar.
        ZoneId zone = organizations.timezoneOf(command.organizationId());
        DeliveryDates.require(command.occurredAt().atZone(zone).toLocalDate(), command.scheduledFor());
        // A line sent without a price takes the price in force when the goods go out: on the delivery day if one was given
        // (as a draft prepared from a standing order does, plan 16), else at the order's date.
        Instant pricedAt = command.scheduledFor() == null ? command.occurredAt()
                : SalesPriceBook.momentOn(command.scheduledFor(), zone, Instant.now());

        List<SalesOrderLineSpec> specs = new ArrayList<>();
        for (SalesOrderLineCommand line : command.lines()) {
            // No price sent: the customer's own price in force at the order's date (or its delivery day), else the
            // catalog's — editable, since a price the caller sends always wins (plan 16).
            BigDecimal unitPrice = line.unitPrice() != null ? line.unitPrice()
                    : priceBook.require(command.organizationId(), command.customerId(), line.productId(),
                            line.uomId(), pricedAt);
            specs.add(lineSpec(command.organizationId(), line.productId(), line.uomId(),
                    line.quantity(), unitPrice));
        }

        String orderNo = preAllocatedOrderNo != null ? preAllocatedOrderNo
                : sequences.next(SequenceRef.of(command.organizationId(), "SALES_ORDER", "SO-"));
        // A hand-made order is never linked to a standing order: that link, with its delivery day, is what makes a
        // draft "the" draft of a template for a day (a unique slot), and only preparing a draft may claim it. A client-
        // supplied template id here once let one organization's order occupy another's slot.
        SalesOrder order = SalesOrder.record(command.organizationId(), command.locationId(),
                where.effectiveOrgUnitId(), command.customerId(), null, orderNo,
                command.occurredAt(), command.scheduledFor(), command.memo(), specs);
        SalesOrder saved = orders.saveAndFlush(order);
        metrics.documentPosted("sales_order");
        return saved;
    }

    /**
     * One line, converted into the product's base unit; {@code unitPrice} null leaves it unpriced
     * (a prepared draft, plan 16). A positive quantity can round to zero converting into the base
     * unit (0.0004 of a unit worth 0.001 base, at quantity scale 6) — refused by name here, not
     * left to the aggregate's programming-error guard (module-auditor, seventh pass).
     */
    private SalesOrderLineSpec lineSpec(UUID organizationId, UUID productId, UUID uomId,
                                        BigDecimal quantity, BigDecimal unitPrice) {
        validation.requireActiveProductInOrg(productId, organizationId);
        ConvertedLine converted = uomConverter.convert(productId, quantity,
                unitPrice != null ? unitPrice : BigDecimal.ZERO, uomId, baseUomOf(productId));
        if (converted.quantity().signum() == 0) {
            throw new DomainException(QUANTITY_BELOW_BASE_UNIT_PRECISION,
                    quantity + " of unit " + uomId + " rounds to zero in the base unit",
                    Map.of("productId", productId.toString(), "quantity", quantity));
        }
        return new SalesOrderLineSpec(productId, uomId, converted.quantity(),
                unitPrice != null ? converted.unitCost() : null, quantity, unitPrice);
    }

    private UUID baseUomOf(UUID productId) {
        return products.baseUomOf(productId)
                .orElseThrow(() -> new IllegalStateException("product " + productId + " has no base unit"));
    }

    /**
     * Package-visible for {@code RecurringOrderTemplateService}, step one of preparing a draft: the
     * checks and the lines of the unpriced DRAFT for one delivery date of {@code template} (plan 16),
     * one line per slot due — everything short of an order number. {@code SELL} at the template's
     * location is checked here, like every order creation. Split from {@link #saveDraft} so a batch
     * takes the organization's order-number lock only after every template is locked and checked:
     * that lock is held to commit, and holding it while still locking templates both deadlocked two
     * overlapping batches and kept every other sale in the organization waiting (module-auditor).
     */
    DraftPlan planDraft(RecurringOrderTemplate template, LocalDate date, List<DeliverySlot> dueSlots) {
        authorization.require(SalesPermission.SELL, ScopeRef.location(template.getLocationId()));
        UUID organizationId = template.getOrganizationId();
        LocationView where = validation.requireSellingLocation(template.getLocationId(), organizationId);
        validation.requireActiveCustomerInOrg(template.getCustomerId(), organizationId);
        List<SalesOrderLineSpec> specs = dueSlots.stream()
                .map(slot -> lineSpec(organizationId, slot.getProductId(), slot.getUomId(),
                        slot.getQuantity(), null))
                .toList();
        Instant occurredAt = date.atStartOfDay(organizations.timezoneOf(organizationId)).toInstant();
        return new DraftPlan(template, date, occurredAt, where.effectiveOrgUnitId(), specs);
    }

    /** Step two: numbers and saves a {@link #planDraft planned} draft. Nothing here may fail on the
     *  caller's input any more — only the order number and the write are left. */
    SalesOrder saveDraft(DraftPlan plan) {
        RecurringOrderTemplate template = plan.template();
        String orderNo = sequences.next(SequenceRef.of(template.getOrganizationId(), "SALES_ORDER", "SO-"));
        SalesOrder order = SalesOrder.prepare(template.getOrganizationId(), template.getLocationId(),
                plan.orgUnitId(), template.getCustomerId(), template.getId(), plan.date(), orderNo,
                plan.occurredAt(), template.getMemo(), plan.lines());
        SalesOrder saved = orders.saveAndFlush(order);
        metrics.documentPosted("sales_order");
        return saved;
    }

    /** A checked, not yet numbered, draft — {@link #planDraft} to {@link #saveDraft}. */
    record DraftPlan(RecurringOrderTemplate template, LocalDate date, Instant occurredAt,
                     @Nullable UUID orgUnitId, List<SalesOrderLineSpec> lines) {
    }

    /** Staff setting (or changing) one DRAFT line's price before confirming — typed, never looked
     *  up; the aggregate refuses once the order is confirmed. */
    @Transactional
    public IdempotentResult<SalesOrderResponse> priceLine(String idempotencyKey,
                                                          PriceSalesOrderLineCommand command) {
        return idempotency.execute("sales.salesOrder.priceLine", scopedKey(idempotencyKey),
                command, 200, SalesOrderResponse.class, () -> {
                    SalesOrder order = requireLockedFor(command.salesOrderId(), SalesPermission.SELL);
                    SalesOrderLine line = order.getLines().stream()
                            .filter(l -> l.getId().equals(command.lineId())).findFirst()
                            .orElseThrow(() -> DomainException.notFound(SALES_ORDER_LINE_NOT_FOUND,
                                    "sales order line", command.lineId()));
                    priceLine(order, line, command.unitPrice());
                    orders.flush();
                    return toResponse(order);
                });
    }

    /** Both views of the price from the one entered in the line's own unit — the base-unit view
     *  converted exactly as {@link #lineSpec} does at creation. */
    private void priceLine(SalesOrder order, SalesOrderLine line, BigDecimal enteredUnitPrice) {
        BigDecimal baseUnitPrice = uomConverter.convert(line.getProductId(), line.getEnteredQuantity(),
                enteredUnitPrice, line.getUomId(), baseUomOf(line.getProductId())).unitCost();
        order.priceLine(line.getId(), baseUnitPrice, enteredUnitPrice);
    }

    /** When an unpriced draft line takes its price from — see {@link SalesPriceBook#momentOn}. */
    private Instant pricingMoment(SalesOrder order) {
        if (order.getScheduledFor() == null) {
            return order.getOccurredAt();
        }
        return SalesPriceBook.momentOn(order.getScheduledFor(),
                organizations.timezoneOf(order.getOrganizationId()), Instant.now());
    }

    @Transactional
    public IdempotentResult<SalesOrderResponse> confirm(String idempotencyKey, UUID id) {
        return idempotency.execute("sales.salesOrder.confirm", scopedKey(idempotencyKey),
                id, 200, SalesOrderResponse.class,
                () -> toResponse(doConfirm(requireLockedFor(id, SalesPermission.SELL))));
    }

    /**
     * How long a confirmed order's stock hold survives before {@code ReservationExpirySweeper}
     * reclaims it. Relative to real time, not {@code order.occurredAt()} — a reservation is a
     * physical, operational hold starting the moment it's actually taken, not a historical ledger
     * fact; a backdated {@code occurredAt} (a staged order entered a day late) would otherwise put
     * {@code expiresAt} in the past immediately, failing every confirm with
     * {@code RESERVATION_EXPIRES_AT_NOT_FUTURE}.
     *
     * <p><strong>Three days, not the original seven</strong> (definition-of-done-auditor, third
     * pass, live, for a dairy distributor specifically): {@code ReservationServiceImpl}'s own FEFO
     * pass excludes any batch expiring before {@code expiresAt} — this constant, in effect, sets the
     * shortest remaining shelf life this system will sell at all, on every path: a staged confirm, a
     * quick sale (the previous javadoc's claim that this window is "never actually exercised" on
     * that path was false — quick-sale reserves through this exact same code), and a delivery
     * reversal's own re-reservation. At seven days, any batch inside a normal shelf life could not
     * be sold a few days before it expired even though it was still genuinely good stock — the exact
     * opposite of what a perishable-goods business needs. Three days keeps a real multi-day staged
     * order (plan 14's own "Why") deliverable without also blocking the sale of everything in its
     * last week of life. This is a business policy choice, not a technical constant — confirmed with
     * the human; revisit per-product if a real customer contract ever needs something more precise
     * than one flat number for the whole catalog.
     */
    private static final java.time.Duration RESERVATION_HOLD = java.time.Duration.ofDays(3);

    /** Package-visible for {@code QuickSaleService} — takes the already-locked order (created and
     *  flushed moments earlier in the same transaction) directly, skipping a redundant re-lock. */
    SalesOrder doConfirm(SalesOrder order) {
        // Re-checked here, not just at doCreate — the customer could have been archived any time
        // between a DRAFT order sitting around and this confirm (definition-of-done-auditor, third
        // pass, live: an archived customer's creditLimitOf comes back empty, which
        // requireWithinCreditLimit reads as "no limit configured" — CreditPolicyQuery's own contract
        // deliberately conflates "archived" and "genuinely unlimited" into the same empty answer, so
        // an archived customer got unlimited credit instead of being refused outright). This throws
        // CUSTOMER_INACTIVE before the credit check ever runs, closing the gap without needing to
        // change that published contract.
        validation.requireActiveCustomerInOrg(order.getCustomerId(), order.getOrganizationId());
        // A prepared draft's empty prices are filled here, before the credit check needs a total —
        // from the delivery date's customer price, else the catalog's; neither is PRICE_REQUIRED
        // and nothing is confirmed (plan 16). A price staff typed on the draft is kept as it is.
        Instant pricedAt = order.getLines().stream().allMatch(SalesOrderLine::isPriced) ? null
                : pricingMoment(order);
        for (SalesOrderLine line : order.getLines()) {
            if (!line.isPriced()) {
                priceLine(order, line, priceBook.require(order.getOrganizationId(), order.getCustomerId(),
                        line.getProductId(), line.getUomId(), pricedAt));
            }
        }
        requireWithinCreditLimit(order);
        order.confirm();
        Instant expiresAt = Instant.now().plus(RESERVATION_HOLD);
        // Sorted by product id — module-auditor, third pass, live: two orders each listing the same
        // two products in opposite order, confirmed at once, deadlocked 30/30 runs. reserve() sorts
        // its own batch-row locks within one call, but nothing sorted the *sequence* of reserve()
        // calls across an order's own lines, so two confirms could lock the same two stock_balance
        // rows in opposite order across calls. This closes the cross-product case (this class of
        // deadlock does not need the finer per-batch ordering DeliveryService.consumeAgainstReservations
        // needs, because reserve() is called once per line/product here, never once per batch — each
        // call already sorts its own candidate batches internally).
        List<SalesOrderLine> sortedLines = order.getLines().stream()
                .sorted(Comparator.comparing(SalesOrderLine::getProductId))
                .toList();
        for (SalesOrderLine line : sortedLines) {
            reservations.reserve(new ReserveStockCommand(order.getLocationId(), line.getProductId(),
                    null, line.getOrderedQuantity(), "SALES_ORDER", order.getId(), line.getId(),
                    expiresAt));
        }
        orders.flush();
        return order;
    }

    /** Every status a customer's other orders can be in and still represent real commitment —
     *  {@code DRAFT} has reserved nothing yet; {@code CANCELLED} has none. {@code CLOSED} is
     *  included deliberately: it means "no more delivery is expected," not "nothing is owed" — a
     *  closed order can still hold delivered, unbilled value (module-auditor, third pass, live: an
     *  order delivered 810 of 900, closed without ever being invoiced, made that 810 invisible to
     *  every other order's credit check). */
    private static final List<SalesOrderStatus> OPEN_STATUSES = List.of(
            SalesOrderStatus.CONFIRMED, SalesOrderStatus.PARTIALLY_DELIVERED,
            SalesOrderStatus.DELIVERED, SalesOrderStatus.CLOSED);

    /**
     * Compares the customer's credit limit against posted AR <strong>plus</strong> the uninvoiced
     * commitment of every other order of theirs still {@link #OPEN_STATUSES open}. {@code
     * outstandingReceivable} only ever sees invoiced amounts; a confirmed order has already
     * committed real stock and real intent to bill regardless of how much of it has been delivered,
     * closed or invoiced yet.
     *
     * <p>Computed per line, in quantities, priced from the order line's own quote — not as two
     * dollar-value sums subtracted from each other. An earlier version summed {@code ordered value}
     * and {@code invoiced value} separately, each at whatever price its own rows happened to carry,
     * and subtracted the totals; invoicing a line above its order price then made the subtraction go
     * negative and quietly lower the customer's computed exposure (module-auditor, third pass, live:
     * an order invoiced above its own price cancelled out real posted AR in this very check). A
     * line's committed quantity is {@code delivered} once the order is {@code CLOSED} (nothing more
     * will ever be delivered against it) or {@code ordered} otherwise; subtracting the line's own
     * {@code invoiced} quantity and flooring at zero, then pricing the remainder from the line's quote
     * ({@code SalesOrderLine.quotedAmount}, plan 15), keeps every figure in this check priced the way
     * the order itself commits to charging, never the way any one invoice happened to bill it.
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
        BigDecimal committedElsewhere = orders
                .findLineExposureRowsForOtherOrders(order.getCustomerId(), order.getId(), OPEN_STATUSES)
                .stream()
                .map(row -> {
                    SalesOrderStatus status = (SalesOrderStatus) row[0];
                    BigDecimal ordered = (BigDecimal) row[1];
                    BigDecimal delivered = (BigDecimal) row[2];
                    BigDecimal enteredQuantity = (BigDecimal) row[3];
                    BigDecimal enteredUnitPrice = (BigDecimal) row[4];
                    BigDecimal invoicedQty = (BigDecimal) row[5];
                    BigDecimal committedQty = status == SalesOrderStatus.CLOSED ? delivered : ordered;
                    BigDecimal uninvoicedQty = committedQty.subtract(invoicedQty).max(BigDecimal.ZERO);
                    // Priced from the quote, like everything else the line bills (plan 15).
                    return SalesOrderLine.quotedAmount(uninvoicedQty, ordered, enteredQuantity,
                            enteredUnitPrice);
                })
                .reduce(BigDecimal.ZERO, BigDecimal::add);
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
                    SalesOrder order = requireLockedFor(id, SalesPermission.MANAGE);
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
                    SalesOrder order = requireLockedFor(id, SalesPermission.MANAGE);
                    order.close();
                    releaseActiveReservations(order.getId());
                    orders.flush();
                    return toResponse(order);
                });
    }

    /**
     * Gives back every still-{@code ACTIVE} reservation this order holds — module-auditor, live: a
     * cancelled {@code CONFIRMED} order's hold otherwise survives untouched for the full
     * {@link #RESERVATION_HOLD} window, making stock nobody will ever collect unsellable to anyone
     * else in the meantime. {@link ReservationService#release} is a no-op only on a reservation
     * already {@code RELEASED}/{@code EXPIRED} — a {@code CONSUMED} one throws {@code
     * RESERVATION_NOT_ACTIVE} (its own javadoc; module-auditor found this comment previously claimed
     * otherwise). Safe here only because of the {@code status() == ACTIVE} filter below — this never
     * calls {@code release} on anything {@code CONSUMED} in the first place, so {@code cancel}'s
     * nothing-reserved-yet case (a {@code DRAFT} order) and {@code close}'s partially-consumed-
     * remainder case both just release whatever is still {@code ACTIVE}, with no location needed.
     *
     * <p>Sorted by (product, batch) before releasing, not {@code findBySourceDoc}'s own unordered
     * return — module-auditor, fourth pass, live: {@code release} locks the same {@code
     * stock_balance} row {@code consume}/{@code reserve} do, and this order's reservations can span
     * more than one product, so an unordered release sequence could invert against a concurrent
     * {@code reserve}/{@code consumeAgainstReservations} call's own (product, batch) order — the
     * identical within-command lock-ordering problem {@code DeliveryService
     * .consumeAgainstReservations}'s own javadoc explains in full.
     */
    private void releaseActiveReservations(UUID orderId) {
        List<StockReservationView> toRelease = reservationQuery
                .findBySourceDoc("SALES_ORDER", orderId).stream()
                .filter(r -> r.status() == ReservationStatus.ACTIVE)
                .sorted(Comparator.comparing(StockReservationView::productId)
                        .thenComparing(StockReservationView::batchId,
                                Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();
        for (StockReservationView reservation : toRelease) {
            reservations.release(reservation.id());
        }
    }

    // ---------------------------------------------------------------- queries

    public SalesOrderResponse getById(UUID id) {
        return toResponse(requireReadable(id));
    }

    /**
     * The organization's sales orders, newest first by {@code (occurred_at, id)}: those at every location the
     * caller's {@code SALES.READ} reaches (core plan 25 - a regional manager sees the whole region), narrowed to
     * {@code locationId} and/or to orders stamped with {@code orgUnitId} or a unit beneath it. Out of
     * scope reads as an empty page, indistinguishable from "none yet" (rule 16).
     */
    @Transactional(readOnly = true)
    public CursorPage<SalesOrderResponse> listFor(UUID organizationId, @Nullable UUID locationId,
                                                  @Nullable UUID orgUnitId, @Nullable UUID customerId, @Nullable SalesOrderStatus status,
                                                  @Nullable String q, @Nullable String cursor, int limit) {
        Optional<List<DocumentKeyset.Condition>> where = places.conditions(organizationId, locationId, orgUnitId)
                .map(c -> DocumentKeyset.and(c, DocumentKeyset.containing(q, "order_no")));
        if (where.isEmpty()) {
            return CursorPage.empty();
        }
        int size = Cursor.limit(limit);
        List<DocumentKeyset.Row> rows = DocumentKeyset.page(jdbc, "sales.sales_order", organizationId,
                withPlaces(where.get(), DocumentKeyset.filters("customer_id", customerId, "status", status == null ? null : status.name())),
                null, null, DocumentKeyset.after(cursor, LIST_TAG), size);
        List<DocumentKeyset.Row> kept = rows.size() > size ? rows.subList(0, size) : rows;
        Map<UUID, SalesOrder> byId = new HashMap<>();
        orders.findAllWithLinesByIdIn(kept.stream().map(DocumentKeyset.Row::id).toList())
                .forEach(o -> byId.put(o.getId(), o));
        List<SalesOrderResponse> items = toResponses(kept.stream().map(r -> byId.get(r.id())).toList());
        return new CursorPage<>(items, rows.size() > size ? DocumentKeyset.next(LIST_TAG, kept.getLast()) : null);
    }

    private static final String LIST_TAG = "sales-orders";

    /** The place conditions followed by the list's own filters, in one list for {@code DocumentKeyset.page}. */
    static List<DocumentKeyset.Condition> withPlaces(List<DocumentKeyset.Condition> place,
                                                     List<DocumentKeyset.Condition> more) {
        List<DocumentKeyset.Condition> all = new ArrayList<>(place);
        all.addAll(more);
        return all;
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
        requireReadVisible(order, id);
        return order;
    }

    /** Loads and locks (every write here goes through this one method, so "the order row is locked
     *  for the whole operation" stays a single rule rather than something to remember per
     *  transition). Checks READ first (404, not 403 — rule 16), then {@code action}; both are checked
     *  at the order's own location (an organization grant covers it). */
    private SalesOrder requireLockedFor(UUID id, SalesPermission action) {
        SalesOrder order = lockOrThrow(id);
        requireReadVisible(order, id);
        authorization.require(action, ScopeRef.location(order.getLocationId()));
        return order;
    }

    private SalesOrder lockOrThrow(UUID id) {
        return orders.findForUpdate(id)
                .orElseThrow(() -> DomainException.notFound(SALES_ORDER_NOT_FOUND, "sales order", id));
    }

    private void requireReadVisible(SalesOrder order, UUID id) {
        if (!authorization.has(SalesPermission.READ, ScopeRef.location(order.getLocationId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", id,
                    Map.of("permission", SalesPermission.READ.code(),
                            "scopeType", "LOCATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(SALES_ORDER_NOT_FOUND, "sales order", id);
        }
    }

    private String scopedKey(String idempotencyKey) {
        return authorization.current().id() + ":" + idempotencyKey;
    }

    /** Package-visible for {@code QuickSaleService} — builds the response DTO for the order it just
     *  created/confirmed, without a separate authorized read (it already holds {@code SELL} on this
     *  order's own location, established at {@link #doCreate}). */
    SalesOrderResponse toResponse(SalesOrder order) {
        return toResponses(List.of(order)).getFirst();
    }

    /** Codes and names for a whole page at once — one lookup per referenced type (core plan 19b). */
    List<SalesOrderResponse> toResponses(List<SalesOrder> page) {
        SalesLabels.Request request = labels.request().baseUnits();
        for (SalesOrder order : page) {
            request.location(order.getLocationId()).customer(order.getCustomerId()).deliveryPoints(order.getOrganizationId());
            order.getLines().forEach(line -> request.product(line.getProductId()).uom(line.getUomId()));
        }
        SalesLabels.Labels names = request.resolve();
        return page.stream().map(order -> {
            CustomerSummary customer = names.customer(order.getCustomerId());
            List<SalesOrderLineResponse> lines = order.getLines().stream().map(line -> {
                ProductSummary product = names.product(line.getProductId());
                return new SalesOrderLineResponse(line.getId(), line.getLineNo(), line.getProductId(),
                        product.code(), product.name(), line.getUomId(), names.uom(line.getUomId()).code(),
                        names.baseUom(line.getProductId()).id(), names.baseUom(line.getProductId()).code(),
                        line.getOrderedQuantity(), line.getDeliveredQuantity(), line.getUnitPrice(),
                        line.getEnteredQuantity(), line.getEnteredUnitPrice(),
                        line.isPriced() ? line.lineTotal() : null);
            }).toList();
            return new SalesOrderResponse(order.getId(), order.getOrganizationId(), order.getLocationId(),
                    names.location(order.getLocationId()).code(), order.getOrgUnitId(),
                    order.getCustomerId(), customer.code(),
                    customer.name(), names.deliveryPoint(order.getCustomerId()), order.getSourceTemplateId(), order.getScheduledFor(), order.getOrderNo(),
                    order.getStatus(), order.getOccurredAt(), order.getMemo(), order.getVersion(), order.getCreatedBy(), lines);
        }).toList();
    }
}
