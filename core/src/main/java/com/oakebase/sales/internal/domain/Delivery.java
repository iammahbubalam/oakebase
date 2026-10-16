package com.oakebase.sales.internal.domain;

import com.oakebase.platform.api.error.DomainException;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.oakebase.sales.internal.error.SalesError.CANNOT_REVERSE_A_REVERSAL;

/**
 * A physical delivering event — append-only, {@code journal_entry}'s shape: no
 * {@code AuditableEntity}, no setter, no update. Mirrors {@code purchasing.GoodsReceipt} in
 * spirit, but built in two phases rather than one, for a reason {@code GoodsReceipt} never had to
 * solve: each line's cost/batch is not known upfront (it comes back from
 * {@code inventory.ReservationService.consume}, which itself needs this delivery's own persisted
 * id as {@code sourceDocId} to stamp the stock movement it posts — CLAUDE.md forbids hand-rolling a
 * UUIDv7 to sidestep that, so the id must come from a real persist first).
 *
 * <p>{@link #open} creates the header alone and is flushed immediately by the caller to obtain a
 * real id; {@link #addLine} is then called once per actual reservation drawn from (which may be
 * more than once per line the caller requested, when FEFO split that line's hold across more than
 * one batch) using that id, already resolved, as {@code sourceDocId}.
 *
 * <p>{@code customerId}/{@code organizationId}/{@code locationId} are supplied by
 * the caller ({@code DeliveryService}) already resolved from the locked {@code SalesOrder} — never
 * accepted independently, so a delivery header can never disagree with its own order about who or
 * where it's for; the location in particular must match, since a location sells from its own stock and
 * that is where the stock was reserved.
 */
@Entity
@Table(name = "delivery", schema = "sales")
public class Delivery {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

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

    @Column(name = "sales_order_id", nullable = false, updatable = false)
    private UUID salesOrderId;

    @Column(name = "delivery_no", nullable = false, length = 30, updatable = false)
    private String deliveryNo;

    @Column(name = "reversal_of_id", updatable = false)
    private UUID reversalOfId;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "memo", length = 500, updatable = false)
    private String memo;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @OneToMany(mappedBy = "delivery", cascade = CascadeType.ALL)
    @OrderBy("lineNo ASC")
    private List<DeliveryLine> lines = new ArrayList<>();

    protected Delivery() {
    }

    private Delivery(UUID organizationId, UUID locationId, UUID orgUnitId, UUID customerId,
                     UUID salesOrderId, String deliveryNo, UUID reversalOfId, Instant occurredAt,
                     String memo, UUID createdBy) {
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.locationId = Objects.requireNonNull(locationId, "locationId");
        this.orgUnitId = orgUnitId;
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        this.salesOrderId = Objects.requireNonNull(salesOrderId, "salesOrderId");
        this.deliveryNo = Objects.requireNonNull(deliveryNo, "deliveryNo");
        this.reversalOfId = reversalOfId;
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        this.memo = memo;
        this.createdBy = createdBy;
    }

    /** Header only — no lines yet. The caller flushes immediately to obtain a real {@code id}
     *  before consuming any reservation, then calls {@link #addLine} per actual consumption. */
    public static Delivery open(UUID organizationId, UUID locationId, UUID orgUnitId, UUID customerId,
                                UUID salesOrderId, String deliveryNo, Instant occurredAt, String memo,
                                UUID createdBy) {
        return new Delivery(organizationId, locationId, orgUnitId, customerId, salesOrderId,
                deliveryNo, null, occurredAt, memo, createdBy);
    }

    /** @param quantity always positive — the physical amount this line represents. */
    public void addLine(UUID salesOrderLineId, UUID productId, UUID uomId, UUID batchId,
                        BigDecimal quantity, BigDecimal unitCost) {
        lines.add(new DeliveryLine(this, salesOrderId, salesOrderLineId, lines.size() + 1,
                productId, uomId, batchId, quantity, unitCost));
    }

    /** The COGS this delivery posts: each line rounded to money scale, then summed — the amount
     *  {@code DeliveryService} posts, and whether it posts at all. */
    public BigDecimal totalCost() {
        return lines.stream().map(DeliveryLine::totalCost).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /**
     * Mirrors every line at the <strong>same</strong> positive quantity and cost — unlike
     * {@code GoodsReceipt.reverse()}, which negates the quantity it stores, because
     * {@code DeliveryLine.quantity} is always positive by convention (see its own javadoc and the
     * migration's comment on why). The service gives stock back with an explicit
     * {@code MovementType.RECEIPT} call at this same magnitude — there is no sign to flip here.
     *
     * @throws DomainException {@code SALES.CANNOT_REVERSE_A_REVERSAL} if this delivery is itself a
     *         reversal — the caller has already checked this delivery has not itself been reversed
     *         before (the unique partial index is the database twin).
     */
    public Delivery reverse(String deliveryNo, Instant occurredAt, String memo, UUID createdBy) {
        if (reversalOfId != null) {
            throw new DomainException(CANNOT_REVERSE_A_REVERSAL,
                    "delivery " + this.deliveryNo + " is itself a reversal and cannot be reversed");
        }
        Delivery mirror = new Delivery(organizationId, locationId, orgUnitId, customerId,
                salesOrderId, deliveryNo, id, occurredAt, memo, createdBy);
        int lineNo = 1;
        for (DeliveryLine line : lines) {
            mirror.lines.add(new DeliveryLine(mirror, salesOrderId, line.getSalesOrderLineId(),
                    lineNo++, line.getProductId(), line.getUomId(), line.getBatchId(),
                    line.getQuantity(), line.getUnitCost()));
        }
        return mirror;
    }

    public UUID getId() {
        return id;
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

    public UUID getSalesOrderId() {
        return salesOrderId;
    }

    public String getDeliveryNo() {
        return deliveryNo;
    }

    public UUID getReversalOfId() {
        return reversalOfId;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public String getMemo() {
        return memo;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public List<DeliveryLine> getLines() {
        return List.copyOf(lines);
    }

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof Delivery that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return Delivery.class.hashCode();
    }
}
