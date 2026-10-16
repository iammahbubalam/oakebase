package com.oakebase.purchasing.internal.domain;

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

import static com.oakebase.purchasing.internal.error.PurchasingError.CANNOT_REVERSE_A_REVERSAL;

/**
 * A physical receiving event — append-only, {@code journal_entry}'s shape: no
 * {@code AuditableEntity} (that base carries {@code updated_at}/{@code @Version}, which an
 * append-only row must never have), no setter, no {@code update}. A mis-keyed receipt is corrected
 * with {@link #reverse}, which mirrors every line with negated quantity and never touches this row
 * — the identical correction path {@code JournalEntry} already has, which the first draft of this
 * plan did not give this table, proven during the design review to permanently strand
 * {@code PurchaseOrder} capacity otherwise.
 *
 * <p>{@code supplierId}/{@code organizationId} are supplied by the caller
 * ({@code GoodsReceiptService}) already resolved from the locked {@code PurchaseOrder} — never
 * accepted independently, so a GRN header can never disagree with its own PO about which supplier
 * the goods came from.
 */
@Entity
@Table(name = "goods_receipt", schema = "purchasing")
public class GoodsReceipt {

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

    @Column(name = "supplier_id", nullable = false, updatable = false)
    private UUID supplierId;

    @Column(name = "purchase_order_id", nullable = false, updatable = false)
    private UUID purchaseOrderId;

    @Column(name = "grn_no", nullable = false, length = 30, updatable = false)
    private String grnNo;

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

    @OneToMany(mappedBy = "goodsReceipt", cascade = CascadeType.ALL)
    @OrderBy("lineNo ASC")
    private List<GoodsReceiptLine> lines = new ArrayList<>();

    protected GoodsReceipt() {
    }

    private GoodsReceipt(UUID organizationId, UUID locationId, UUID orgUnitId, UUID supplierId,
                         UUID purchaseOrderId, String grnNo, UUID reversalOfId, Instant occurredAt,
                         String memo, UUID createdBy) {
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.locationId = Objects.requireNonNull(locationId, "locationId");
        this.orgUnitId = orgUnitId;
        this.supplierId = Objects.requireNonNull(supplierId, "supplierId");
        this.purchaseOrderId = Objects.requireNonNull(purchaseOrderId, "purchaseOrderId");
        this.grnNo = Objects.requireNonNull(grnNo, "grnNo");
        this.reversalOfId = reversalOfId;
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        this.memo = memo;
        this.createdBy = createdBy;
    }

    /** @param lineSpecs each already resolved to a real base-unit quantity/cost and (if
     *                   batch-tracked) a real batch id — the service's job, not this factory's. */
    public static GoodsReceipt receive(UUID organizationId, UUID locationId, UUID orgUnitId,
                                       UUID supplierId, UUID purchaseOrderId, String grnNo,
                                       Instant occurredAt, String memo, UUID createdBy,
                                       List<GoodsReceiptLineSpec> lineSpecs) {
        Objects.requireNonNull(lineSpecs, "lineSpecs");
        if (lineSpecs.isEmpty()) {
            throw new IllegalArgumentException("a goods receipt needs at least one line");
        }
        GoodsReceipt receipt = new GoodsReceipt(organizationId, locationId, orgUnitId, supplierId,
                purchaseOrderId, grnNo, null, occurredAt, memo, createdBy);
        int lineNo = 1;
        for (GoodsReceiptLineSpec spec : lineSpecs) {
            receipt.lines.add(new GoodsReceiptLine(receipt, purchaseOrderId,
                    spec.purchaseOrderLineId(), lineNo++, spec.productId(), spec.uomId(),
                    spec.batchId(), spec.quantity(), spec.unitCost()));
        }
        return receipt;
    }

    /** Mirrors every line with negated quantity, same cost — the caller has already checked this
     *  receipt has not been reversed before (the unique partial index is the database twin). */
    public GoodsReceipt reverse(String grnNo, Instant occurredAt, String memo, UUID createdBy) {
        if (reversalOfId != null) {
            throw new DomainException(CANNOT_REVERSE_A_REVERSAL,
                    "goods receipt " + this.grnNo + " is itself a reversal and cannot be reversed");
        }
        GoodsReceipt mirror = new GoodsReceipt(organizationId, locationId, orgUnitId, supplierId,
                purchaseOrderId, grnNo, id, occurredAt, memo, createdBy);
        int lineNo = 1;
        for (GoodsReceiptLine line : lines) {
            mirror.lines.add(new GoodsReceiptLine(mirror, purchaseOrderId,
                    line.getPurchaseOrderLineId(), lineNo++, line.getProductId(), line.getUomId(),
                    line.getBatchId(), line.getQuantity().negate(), line.getUnitCost()));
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

    public UUID getSupplierId() {
        return supplierId;
    }

    public UUID getPurchaseOrderId() {
        return purchaseOrderId;
    }

    public String getGrnNo() {
        return grnNo;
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

    public List<GoodsReceiptLine> getLines() {
        return List.copyOf(lines);
    }

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof GoodsReceipt that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return GoodsReceipt.class.hashCode();
    }

    /** One line to build into a new {@link GoodsReceipt}. */
    public record GoodsReceiptLineSpec(
            UUID purchaseOrderLineId, UUID productId, UUID uomId, UUID batchId,
            BigDecimal quantity, BigDecimal unitCost) {
    }
}
