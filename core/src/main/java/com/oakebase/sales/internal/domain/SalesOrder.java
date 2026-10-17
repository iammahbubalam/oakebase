package com.oakebase.sales.internal.domain;

import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.jpa.AuditableEntity;
import com.oakebase.sales.api.type.SalesOrderStatus;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.oakebase.sales.internal.error.SalesError.CANNOT_CANCEL_PARTIALLY_DELIVERED;
import static com.oakebase.sales.internal.error.SalesError.CANNOT_CLOSE_NOTHING_DELIVERED;
import static com.oakebase.sales.internal.error.SalesError.OVER_DELIVERY;
import static com.oakebase.sales.internal.error.SalesError.PRICE_REQUIRED;
import static com.oakebase.sales.internal.error.SalesError.SALES_ORDER_ALREADY_CANCELLED;
import static com.oakebase.sales.internal.error.SalesError.SALES_ORDER_ALREADY_CLOSED;
import static com.oakebase.sales.internal.error.SalesError.SALES_ORDER_LINE_NOT_FOUND;
import static com.oakebase.sales.internal.error.SalesError.SALES_ORDER_NOT_CONFIRMED;
import static com.oakebase.sales.internal.error.SalesError.SALES_ORDER_NOT_DRAFT;

/**
 * The only document in this module with a draft/confirm lifecycle (plan 14's "Why", direct mirror
 * of {@code purchasing.PurchaseOrder}). Its central concurrency guarantee — the zero-tolerance
 * over-delivery rule actually holding under concurrent deliveries — depends entirely on the caller
 * (a {@code Delivery} being created) locking this row (a real {@code SELECT ... FOR UPDATE}, in
 * {@code SalesOrderService}) before calling {@link #recordDelivery}. Same reasoning as
 * {@code PurchaseOrder.recordReceipt}: without the lock, two concurrent deliveries each read the
 * same stale {@code deliveredQuantity} and both succeed, and a single delivery naming two lines can
 * bypass the check entirely if validated line-by-line instead of as one summed request —
 * {@link #recordDelivery} guards against the second by summing every incoming line per
 * {@code sales_order_line_id} first, then validating each sum once, before applying any of them.
 *
 * <p>{@link #confirm()} is where credit check and stock reservation happen (in the service, not
 * here — this aggregate only owns its own status/quantity invariants) — the one synchronous
 * checkpoint every sale passes through, whether a human calls it directly (a staged order) or
 * {@code QuickSaleService} calls it immediately after {@link #record} in the same transaction (an
 * instant sale). There is no separate "instant" aggregate or lifecycle — plan 14's own "Why."
 */
@Entity
@Table(name = "sales_order", schema = "sales")
public class SalesOrder extends AuditableEntity {

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "location_id", nullable = false, updatable = false)
    private UUID locationId;

    /**
     * The org unit that answered for the location when this document was recorded - stamped, never looked up
     * later (core plan 25, rule 19), so a reorganization changes only documents recorded afterwards.
     */
    @Column(name = "org_unit_id", updatable = false)
    private UUID orgUnitId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    /** Which {@code RecurringOrderTemplate} this order came from, if any. With {@link #scheduledFor}
     *  it is how preparing a date's drafts twice finds the first; nothing else depends on it. */
    @Column(name = "source_template_id", updatable = false)
    private UUID sourceTemplateId;

    /** The delivery date a draft prepared from {@link #sourceTemplateId} is for (plan 16); null for
     *  every other order. At most one live order per template and date (a partial unique index). */
    @Column(name = "scheduled_for", updatable = false)
    private LocalDate scheduledFor;

    @Column(name = "order_no", nullable = false, length = 30, updatable = false)
    private String orderNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private SalesOrderStatus status = SalesOrderStatus.DRAFT;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "memo", length = 500)
    private String memo;

    @OneToMany(mappedBy = "salesOrder", cascade = CascadeType.ALL)
    @OrderBy("lineNo ASC")
    private List<SalesOrderLine> lines = new ArrayList<>();

    protected SalesOrder() {
    }

    private SalesOrder(UUID organizationId, UUID locationId, UUID orgUnitId, UUID customerId,
                       UUID sourceTemplateId, String orderNo, Instant occurredAt, String memo) {
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.locationId = Objects.requireNonNull(locationId, "locationId");
        this.orgUnitId = orgUnitId;
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        this.sourceTemplateId = sourceTemplateId;
        this.orderNo = Objects.requireNonNull(orderNo, "orderNo");
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        this.memo = memo;
    }

    public static SalesOrder record(UUID organizationId, UUID locationId, UUID orgUnitId,
                                    UUID customerId, UUID sourceTemplateId, String orderNo,
                                    Instant occurredAt, String memo,
                                    List<SalesOrderLineSpec> lineSpecs) {
        return record(organizationId, locationId, orgUnitId, customerId, sourceTemplateId, orderNo, occurredAt,
                null, memo, lineSpecs);
    }

    /**
     * As above, for the day the order is for (core plan 32): {@code scheduledFor} null means "no particular day" and the order
     * belongs to its own day. The date is already checked against the order's day by the service ({@code DeliveryDates}).
     */
    public static SalesOrder record(UUID organizationId, UUID locationId, UUID orgUnitId,
                                    UUID customerId, UUID sourceTemplateId, String orderNo,
                                    Instant occurredAt, LocalDate scheduledFor, String memo,
                                    List<SalesOrderLineSpec> lineSpecs) {
        Objects.requireNonNull(lineSpecs, "lineSpecs");
        if (lineSpecs.isEmpty()) {
            throw new IllegalArgumentException("a sales order needs at least one line");
        }
        SalesOrder order = new SalesOrder(organizationId, locationId, orgUnitId, customerId,
                sourceTemplateId, orderNo, occurredAt, memo);
        order.scheduledFor = scheduledFor;
        int lineNo = 1;
        for (SalesOrderLineSpec spec : lineSpecs) {
            order.lines.add(new SalesOrderLine(order, lineNo++, spec));
        }
        return order;
    }

    /**
     * A DRAFT for one delivery date of a delivery template (plan 16) — its lines usually unpriced,
     * because the price is the one in force on the delivery date, and a draft is often prepared the
     * day before. {@link #confirm()} refuses while any line is still unpriced.
     */
    public static SalesOrder prepare(UUID organizationId, UUID locationId, UUID orgUnitId,
                                     UUID customerId, UUID templateId, LocalDate scheduledFor,
                                     String orderNo, Instant occurredAt, String memo,
                                     List<SalesOrderLineSpec> lineSpecs) {
        SalesOrder order = record(organizationId, locationId, orgUnitId, customerId,
                Objects.requireNonNull(templateId, "templateId"), orderNo, occurredAt, memo, lineSpecs);
        order.scheduledFor = Objects.requireNonNull(scheduledFor, "scheduledFor");
        return order;
    }

    /** Prices one line of a DRAFT — a staff edit before confirming, or confirmation filling in the
     *  delivery date's price. A confirmed order's prices are what the customer agreed to; they never
     *  change. */
    public void priceLine(UUID lineId, BigDecimal unitPrice, BigDecimal enteredUnitPrice) {
        requireDraft();
        requireLine(lineId).price(unitPrice, enteredUnitPrice);
    }

    /** The full amount this order is worth — what {@link #confirm()}'s credit check compares
     *  against the customer's remaining credit headroom. Every line must be priced by then. */
    public BigDecimal total() {
        return lines.stream().map(SalesOrderLine::lineTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public void confirm() {
        requireDraft();
        lines.stream().filter(line -> !line.isPriced()).findFirst().ifPresent(line -> {
            throw new DomainException(PRICE_REQUIRED,
                    "line " + line.getLineNo() + " of order " + orderNo + " has no price",
                    Map.of("lineId", line.getId().toString(), "productId", line.getProductId().toString()));
        });
        status = SalesOrderStatus.CONFIRMED;
    }

    private void requireDraft() {
        if (status != SalesOrderStatus.DRAFT) {
            throw new DomainException(SALES_ORDER_NOT_DRAFT,
                    "sales order " + orderNo + " is " + status + ", not DRAFT");
        }
    }

    /** Only from {@code DRAFT}/{@code CONFIRMED} — equivalent to "nothing delivered yet", since any
     *  delivery moves status to {@code PARTIALLY_DELIVERED}/{@code DELIVERED} immediately. */
    public void cancel() {
        if (status == SalesOrderStatus.CANCELLED) {
            throw new DomainException(SALES_ORDER_ALREADY_CANCELLED,
                    "sales order " + orderNo + " is already cancelled");
        }
        if (status != SalesOrderStatus.DRAFT && status != SalesOrderStatus.CONFIRMED) {
            throw new DomainException(CANNOT_CANCEL_PARTIALLY_DELIVERED,
                    "sales order " + orderNo + " already has deliveries against it (status " + status
                            + ") — close it instead, or correct a delivery with a reversal");
        }
        status = SalesOrderStatus.CANCELLED;
    }

    /** Only from {@code PARTIALLY_DELIVERED} — "some of this went out, no more is expected." */
    public void close() {
        if (status == SalesOrderStatus.CLOSED) {
            throw new DomainException(SALES_ORDER_ALREADY_CLOSED,
                    "sales order " + orderNo + " is already closed");
        }
        if (status != SalesOrderStatus.PARTIALLY_DELIVERED) {
            throw new DomainException(CANNOT_CLOSE_NOTHING_DELIVERED,
                    "sales order " + orderNo + " is " + status + " — close only applies to a "
                            + "partially delivered order");
        }
        status = SalesOrderStatus.CLOSED;
    }

    /**
     * @param deliveryLines every line of the incoming {@code Delivery}, unsummed — this method sums
     *                      them per {@code salesOrderLineId} itself, then validates each sum against
     *                      that line's remaining capacity <strong>once</strong>, before applying any
     *                      of them (identical reasoning to {@code PurchaseOrder.recordReceipt}).
     * @throws DomainException {@code SALES.SALES_ORDER_NOT_CONFIRMED} if this order is not
     *         currently deliverable; {@code SALES.SALES_ORDER_LINE_NOT_FOUND} if a line doesn't
     *         belong to this order; {@code SALES.OVER_DELIVERY} if any line's sum would exceed
     *         remaining — nothing is applied in that case
     */
    public void recordDelivery(List<DeliveryLine> deliveryLines) {
        requireDeliverable();
        Map<UUID, BigDecimal> totals = sumByLine(deliveryLines);
        for (Map.Entry<UUID, BigDecimal> entry : totals.entrySet()) {
            SalesOrderLine line = requireLine(entry.getKey());
            BigDecimal remaining = line.remaining();
            if (entry.getValue().compareTo(remaining) > 0) {
                throw new DomainException(OVER_DELIVERY,
                        "line " + line.getLineNo() + " of order " + orderNo + ": ordered "
                                + line.getOrderedQuantity() + ", already delivered "
                                + line.getDeliveredQuantity() + ", this delivery requests "
                                + entry.getValue(),
                        Map.of("orderedQuantity", line.getOrderedQuantity(),
                                "alreadyDelivered", line.getDeliveredQuantity(),
                                "requested", entry.getValue()));
            }
        }
        for (Map.Entry<UUID, BigDecimal> entry : totals.entrySet()) {
            requireLine(entry.getKey()).applyDelivery(entry.getValue());
        }
        recomputeStatus();
    }

    /** The mirror of {@link #recordDelivery} for a {@code Delivery.reverse()} — gives back exactly
     *  what a real prior delivery took. No over-delivery check: a reversal only ever reduces. */
    public void recordReversal(List<DeliveryLine> reversedLines) {
        Map<UUID, BigDecimal> totals = sumByLine(reversedLines);
        for (Map.Entry<UUID, BigDecimal> entry : totals.entrySet()) {
            requireLine(entry.getKey()).applyReversal(entry.getValue());
        }
        recomputeStatus();
    }

    private void requireDeliverable() {
        if (!canAcceptReservation()) {
            throw new DomainException(SALES_ORDER_NOT_CONFIRMED,
                    "sales order " + orderNo + " is " + status + ", not deliverable");
        }
    }

    /**
     * Whether this order can still be delivered against, and so whether it makes sense to hold a
     * stock reservation for it at all — the exact two statuses {@link #requireDeliverable} itself
     * allows. {@code DeliveryService} calls this before re-reserving capacity a reversal gives back:
     * {@link #recomputeStatus} deliberately never moves a {@code CLOSED}/{@code CANCELLED} order out
     * of that terminal status, so reversing a delivery on a {@code CLOSED} order restores {@code
     * remaining()} capacity that can never actually be delivered against again — without this check,
     * that capacity got re-reserved anyway, blocking real stock for the full reservation hold with
     * nothing that could ever consume it (module-auditor, third pass, live).
     */
    public boolean canAcceptReservation() {
        return status == SalesOrderStatus.CONFIRMED || status == SalesOrderStatus.PARTIALLY_DELIVERED;
    }

    /** Each incoming line is sign-checked on its own before grouping — checking only the per-line
     *  sum would let a negative line hide behind a larger positive one for the same order line. */
    private static Map<UUID, BigDecimal> sumByLine(List<DeliveryLine> deliveryLines) {
        deliveryLines.forEach(line -> Amounts.requirePositive(line.quantity(), "delivery line quantity"));
        return deliveryLines.stream().collect(Collectors.groupingBy(DeliveryLine::salesOrderLineId,
                Collectors.reducing(BigDecimal.ZERO, DeliveryLine::quantity, BigDecimal::add)));
    }

    private SalesOrderLine requireLine(UUID lineId) {
        return lines.stream().filter(l -> l.getId().equals(lineId)).findFirst()
                .orElseThrow(() -> DomainException.notFound(SALES_ORDER_LINE_NOT_FOUND, "sales order line", lineId));
    }

    /** Terminal statuses ({@code CLOSED}/{@code CANCELLED}) never auto-transition out of this. */
    private void recomputeStatus() {
        if (status == SalesOrderStatus.CLOSED || status == SalesOrderStatus.CANCELLED) {
            return;
        }
        boolean allFull = lines.stream().allMatch(SalesOrderLine::isFullyDelivered);
        boolean anyDelivered = lines.stream().anyMatch(l -> l.getDeliveredQuantity().signum() > 0);
        status = allFull ? SalesOrderStatus.DELIVERED
                : anyDelivered ? SalesOrderStatus.PARTIALLY_DELIVERED
                : SalesOrderStatus.CONFIRMED;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public UUID getLocationId() {
        return locationId;
    }

    /** {@code null} when no org unit answered for the location at the time. */
    public UUID getOrgUnitId() {
        return orgUnitId;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public UUID getSourceTemplateId() {
        return sourceTemplateId;
    }

    public LocalDate getScheduledFor() {
        return scheduledFor;
    }

    public String getOrderNo() {
        return orderNo;
    }

    public SalesOrderStatus getStatus() {
        return status;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public String getMemo() {
        return memo;
    }

    public List<SalesOrderLine> getLines() {
        return List.copyOf(lines);
    }

    /** One line of a {@code Delivery}, as {@link #recordDelivery}/{@link #recordReversal} need it —
     *  just enough to sum and validate, not the full persisted line. */
    public record DeliveryLine(UUID salesOrderLineId, BigDecimal quantity) {
    }
}
