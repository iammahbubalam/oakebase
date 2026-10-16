package com.oakebase.purchasing.internal.domain;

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
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The informal flow — goods received from a supplier with no formal paperwork (typically an
 * unregistered individual farmer). Append-only, no draft state, structurally separate from
 * {@link PurchaseOrder}: there is no order to receive against, and none should be invented to make
 * one fit.
 *
 * <p>Plan 13: never settles at creation. Always posts exactly one balanced entry,
 * {@code Dr Inventory / Cr AP_CONTROL[supplier]}, for the full amount — no {@code GRNI}, no VAT
 * line, ever (the target supplier population — unregistered individual farmers — is exactly the
 * case where no input VAT is claimable in the first place). Settlement is always a separate,
 * later {@code SupplierPayment} naming this document as what it pays — "every purchase, formal or
 * informal, becomes a payable invoice; a payment is always its own explicit act."
 */
@Entity
@Table(name = "direct_purchase", schema = "purchasing")
public class DirectPurchase {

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

    @Column(name = "reference_no", nullable = false, length = 30, updatable = false)
    private String referenceNo;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "memo", length = 500, updatable = false)
    private String memo;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @OneToMany(mappedBy = "directPurchase", cascade = CascadeType.ALL)
    @OrderBy("lineNo ASC")
    private List<DirectPurchaseLine> lines = new ArrayList<>();

    protected DirectPurchase() {
    }

    private DirectPurchase(UUID organizationId, UUID locationId, UUID orgUnitId, UUID supplierId,
                           String referenceNo, Instant occurredAt, String memo, UUID createdBy) {
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.locationId = Objects.requireNonNull(locationId, "locationId");
        this.orgUnitId = orgUnitId;
        this.supplierId = Objects.requireNonNull(supplierId, "supplierId");
        this.referenceNo = Objects.requireNonNull(referenceNo, "referenceNo");
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        this.memo = memo;
        this.createdBy = createdBy;
    }

    public static DirectPurchase record(UUID organizationId, UUID locationId, UUID orgUnitId,
                                        UUID supplierId, String referenceNo, Instant occurredAt,
                                        String memo, UUID createdBy,
                                        List<DirectPurchaseLineSpec> lineSpecs) {
        Objects.requireNonNull(lineSpecs, "lineSpecs");
        if (lineSpecs.isEmpty()) {
            throw new IllegalArgumentException("a direct purchase needs at least one line");
        }
        DirectPurchase purchase = new DirectPurchase(organizationId, locationId, orgUnitId,
                supplierId, referenceNo, occurredAt, memo, createdBy);
        int lineNo = 1;
        for (DirectPurchaseLineSpec spec : lineSpecs) {
            purchase.lines.add(new DirectPurchaseLine(purchase, lineNo++, spec.productId(),
                    spec.uomId(), spec.batchId(), spec.quantity(), spec.unitCost()));
        }
        return purchase;
    }

    private static final int MONEY_SCALE = 4;

    /** The full amount this purchase owes the supplier — always 100% payable at creation now
     *  (plan 13); there is no partial settlement at this point any more. Rounded to money scale
     *  here, once, so the amount posted to AP_CONTROL and the amount every later read compares
     *  payments against can never diverge (module-auditor: a line's raw {@code quantity(19,6) *
     *  unitCost(19,4)} product can carry up to 10 decimals, which no payment could ever exactly
     *  exhaust, permanently stranding the document at {@code PARTIALLY_PAID}). */
    public BigDecimal total() {
        return lines.stream().map(DirectPurchaseLine::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(MONEY_SCALE, RoundingMode.HALF_UP);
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

    public String getReferenceNo() {
        return referenceNo;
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

    public List<DirectPurchaseLine> getLines() {
        return List.copyOf(lines);
    }

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof DirectPurchase that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return DirectPurchase.class.hashCode();
    }

    public record DirectPurchaseLineSpec(
            UUID productId, UUID uomId, UUID batchId, BigDecimal quantity, BigDecimal unitCost) {
    }
}
