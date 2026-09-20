package com.oakebase.purchasing.internal.domain;

import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.jpa.AuditableEntity;
import com.oakebase.purchasing.api.type.PurchaseOrderStatus;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.oakebase.purchasing.internal.error.PurchasingError.CANNOT_CANCEL_PARTIALLY_RECEIVED;
import static com.oakebase.purchasing.internal.error.PurchasingError.CANNOT_CLOSE_NOTHING_RECEIVED;
import static com.oakebase.purchasing.internal.error.PurchasingError.OVER_RECEIPT;
import static com.oakebase.purchasing.internal.error.PurchasingError.PO_LINE_NOT_FOUND;
import static com.oakebase.purchasing.internal.error.PurchasingError.PURCHASE_ORDER_ALREADY_CANCELLED;
import static com.oakebase.purchasing.internal.error.PurchasingError.PURCHASE_ORDER_ALREADY_CLOSED;
import static com.oakebase.purchasing.internal.error.PurchasingError.PURCHASE_ORDER_NOT_APPROVED;
import static com.oakebase.purchasing.internal.error.PurchasingError.PURCHASE_ORDER_NOT_DRAFT;

/**
 * The only document in this module with a draft/approval lifecycle (plan 12's "Why"). Its central
 * concurrency guarantee — the zero-tolerance over-receipt rule actually holding under concurrent
 * receipts — depends entirely on the caller (a {@code GoodsReceipt} being created) locking this
 * row (a real {@code SELECT ... FOR UPDATE}, in {@code PurchaseOrderService}) before calling
 * {@link #recordReceipt}. Proven necessary during plan 12's design review: without the lock, two
 * concurrent receipts each read the same stale {@code received_quantity} and both succeed, and a
 * single receipt naming two lines can bypass the check entirely if validated line-by-line instead
 * of as one summed request — {@link #recordReceipt} guards against the second by summing every
 * incoming line per {@code purchase_order_line_id} first, then validating each sum once, before
 * applying any of them.
 */
@Entity
@Table(name = "purchase_order", schema = "purchasing")
public class PurchaseOrder extends AuditableEntity {

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "branch_id", nullable = false, updatable = false)
    private UUID branchId;

    @Column(name = "supplier_id", nullable = false, updatable = false)
    private UUID supplierId;

    @Column(name = "po_no", nullable = false, length = 30, updatable = false)
    private String poNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PurchaseOrderStatus status = PurchaseOrderStatus.DRAFT;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "memo", length = 500)
    private String memo;

    @OneToMany(mappedBy = "purchaseOrder", cascade = CascadeType.ALL)
    @OrderBy("lineNo ASC")
    private List<PurchaseOrderLine> lines = new ArrayList<>();

    protected PurchaseOrder() {
    }

    private PurchaseOrder(UUID organizationId, UUID branchId, UUID supplierId, String poNo,
                          Instant occurredAt, String memo) {
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.branchId = Objects.requireNonNull(branchId, "branchId");
        this.supplierId = Objects.requireNonNull(supplierId, "supplierId");
        this.poNo = Objects.requireNonNull(poNo, "poNo");
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        this.memo = memo;
    }

    public static PurchaseOrder create(UUID organizationId, UUID branchId, UUID supplierId,
                                       String poNo, Instant occurredAt, String memo,
                                       List<PurchaseOrderLineSpec> lineSpecs) {
        Objects.requireNonNull(lineSpecs, "lineSpecs");
        if (lineSpecs.isEmpty()) {
            throw new IllegalArgumentException("a purchase order needs at least one line");
        }
        PurchaseOrder order = new PurchaseOrder(organizationId, branchId, supplierId, poNo,
                occurredAt, memo);
        int lineNo = 1;
        for (PurchaseOrderLineSpec spec : lineSpecs) {
            order.lines.add(new PurchaseOrderLine(order, lineNo++, spec.productId(), spec.uomId(),
                    spec.orderedQuantity(), spec.unitCost(), spec.taxCodeId()));
        }
        return order;
    }

    public void approve() {
        if (status != PurchaseOrderStatus.DRAFT) {
            throw new DomainException(PURCHASE_ORDER_NOT_DRAFT,
                    "purchase order " + poNo + " is " + status + ", not DRAFT");
        }
        status = PurchaseOrderStatus.APPROVED;
    }

    /** Only from {@code DRAFT}/{@code APPROVED} — equivalent to "nothing received yet", since any
     *  receipt moves status to {@code PARTIALLY_RECEIVED}/{@code RECEIVED} immediately. */
    public void cancel() {
        if (status == PurchaseOrderStatus.CANCELLED) {
            throw new DomainException(PURCHASE_ORDER_ALREADY_CANCELLED,
                    "purchase order " + poNo + " is already cancelled");
        }
        if (status != PurchaseOrderStatus.DRAFT && status != PurchaseOrderStatus.APPROVED) {
            throw new DomainException(CANNOT_CANCEL_PARTIALLY_RECEIVED,
                    "purchase order " + poNo + " already has receipts against it (status " + status
                            + ") — close it instead, or correct a receipt with a reversal");
        }
        status = PurchaseOrderStatus.CANCELLED;
    }

    /** Only from {@code PARTIALLY_RECEIVED} — "some of this arrived, no more is expected." */
    public void close() {
        if (status == PurchaseOrderStatus.CLOSED) {
            throw new DomainException(PURCHASE_ORDER_ALREADY_CLOSED,
                    "purchase order " + poNo + " is already closed");
        }
        if (status != PurchaseOrderStatus.PARTIALLY_RECEIVED) {
            throw new DomainException(CANNOT_CLOSE_NOTHING_RECEIVED,
                    "purchase order " + poNo + " is " + status + " — close only applies to a "
                            + "partially received order");
        }
        status = PurchaseOrderStatus.CLOSED;
    }

    /**
     * @param receiptLines every line of the incoming {@code GoodsReceipt}, unsummed — this method
     *                     sums them per {@code purchaseOrderLineId} itself, then validates each sum
     *                     against that line's remaining capacity <strong>once</strong>, before
     *                     applying any of them. Summing here rather than trusting the caller to
     *                     have already summed is what closes the single-request bypass proven live
     *                     in the design review (two lines in one GRN, each individually under a
     *                     line's remaining quantity, together over it).
     * @throws DomainException {@code PURCHASING.PURCHASE_ORDER_NOT_APPROVED} if this PO is not
     *         currently receivable; {@code PURCHASING.PO_LINE_NOT_FOUND} if a line doesn't belong
     *         to this PO; {@code PURCHASING.OVER_RECEIPT} if any line's sum would exceed remaining
     *         — nothing is applied in that case
     */
    public void recordReceipt(List<ReceiptLine> receiptLines) {
        requireReceivable();
        Map<UUID, BigDecimal> totals = sumByLine(receiptLines);
        // Validate every line first — nothing is written unless the whole receipt is valid.
        for (Map.Entry<UUID, BigDecimal> entry : totals.entrySet()) {
            PurchaseOrderLine line = requireLine(entry.getKey());
            BigDecimal remaining = line.remaining();
            if (entry.getValue().compareTo(remaining) > 0) {
                throw new DomainException(OVER_RECEIPT,
                        "line " + line.getLineNo() + " of PO " + poNo + ": ordered "
                                + line.getOrderedQuantity() + ", already received "
                                + line.getReceivedQuantity() + ", this receipt requests "
                                + entry.getValue(),
                        Map.of("orderedQuantity", line.getOrderedQuantity(),
                                "alreadyReceived", line.getReceivedQuantity(),
                                "requested", entry.getValue()));
            }
        }
        for (Map.Entry<UUID, BigDecimal> entry : totals.entrySet()) {
            requireLine(entry.getKey()).applyReceipt(entry.getValue());
        }
        recomputeStatus();
    }

    /** The mirror of {@link #recordReceipt} for a {@code GoodsReceipt.reverse()} — gives back
     *  exactly what a real prior receipt took. No over-receipt check: a reversal only ever reduces. */
    public void recordReversal(List<ReceiptLine> reversedLines) {
        Map<UUID, BigDecimal> totals = sumByLine(reversedLines);
        for (Map.Entry<UUID, BigDecimal> entry : totals.entrySet()) {
            requireLine(entry.getKey()).applyReversal(entry.getValue());
        }
        recomputeStatus();
    }

    private void requireReceivable() {
        if (status != PurchaseOrderStatus.APPROVED && status != PurchaseOrderStatus.PARTIALLY_RECEIVED) {
            throw new DomainException(PURCHASE_ORDER_NOT_APPROVED,
                    "purchase order " + poNo + " is " + status + ", not receivable");
        }
    }

    private static Map<UUID, BigDecimal> sumByLine(List<ReceiptLine> receiptLines) {
        return receiptLines.stream().collect(Collectors.groupingBy(ReceiptLine::purchaseOrderLineId,
                Collectors.reducing(BigDecimal.ZERO, ReceiptLine::quantity, BigDecimal::add)));
    }

    private PurchaseOrderLine requireLine(UUID lineId) {
        return lines.stream().filter(l -> l.getId().equals(lineId)).findFirst()
                .orElseThrow(() -> DomainException.notFound(PO_LINE_NOT_FOUND, "purchase order line", lineId));
    }

    /** Terminal statuses ({@code CLOSED}/{@code CANCELLED}) never auto-transition out of this. */
    private void recomputeStatus() {
        if (status == PurchaseOrderStatus.CLOSED || status == PurchaseOrderStatus.CANCELLED) {
            return;
        }
        boolean allFull = lines.stream().allMatch(PurchaseOrderLine::isFullyReceived);
        boolean anyReceived = lines.stream().anyMatch(l -> l.getReceivedQuantity().signum() > 0);
        status = allFull ? PurchaseOrderStatus.RECEIVED
                : anyReceived ? PurchaseOrderStatus.PARTIALLY_RECEIVED
                : PurchaseOrderStatus.APPROVED;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public String getPoNo() {
        return poNo;
    }

    public PurchaseOrderStatus getStatus() {
        return status;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public String getMemo() {
        return memo;
    }

    public List<PurchaseOrderLine> getLines() {
        return List.copyOf(lines);
    }

    /** One line of a {@code GoodsReceipt}, as {@link #recordReceipt}/{@link #recordReversal} need
     *  it — just enough to sum and validate, not the full persisted line. */
    public record ReceiptLine(UUID purchaseOrderLineId, BigDecimal quantity) {
    }
}
