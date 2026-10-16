package com.oakebase.sales.internal.domain;

import com.oakebase.platform.api.error.DomainException;
import com.oakebase.shared.Money;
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
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.oakebase.sales.internal.error.SalesError.INVOICE_EXCEEDS_DELIVERY;

/**
 * A customer's bill against one or more {@code Delivery} lines — append-only, {@code
 * journal_entry}'s shape. Mirrors {@code purchasing.SupplierInvoice}, without its cost-match check:
 * a sale's {@code unitPrice} is the negotiated selling price, unrelated to the delivery line's own
 * {@code unitCost} (COGS), so there is nothing to compare it against — only quantity is validated,
 * against what the referenced delivery line still has unbilled. No VAT fields at all — deferred to
 * v2/backlog (plan 14's "Why", {@code docs/core/research/vat-tax-architecture.md}); every amount
 * here is net.
 */
@Entity
@Table(name = "sales_invoice", schema = "sales")
public class SalesInvoice {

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

    @Column(name = "invoice_no", nullable = false, length = 30, updatable = false)
    private String invoiceNo;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "memo", length = 500, updatable = false)
    private String memo;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @OneToMany(mappedBy = "salesInvoice", cascade = CascadeType.ALL)
    @OrderBy("lineNo ASC")
    private List<SalesInvoiceLine> lines = new ArrayList<>();

    protected SalesInvoice() {
    }

    private SalesInvoice(UUID organizationId, UUID locationId, UUID orgUnitId, UUID customerId, String invoiceNo,
                         Instant occurredAt, String memo, UUID createdBy) {
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.locationId = Objects.requireNonNull(locationId, "locationId");
        this.orgUnitId = orgUnitId;
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        this.invoiceNo = Objects.requireNonNull(invoiceNo, "invoiceNo");
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        this.memo = memo;
        this.createdBy = createdBy;
    }

    public static SalesInvoice record(UUID organizationId, UUID locationId, UUID orgUnitId, UUID customerId,
                                      String invoiceNo, Instant occurredAt, String memo,
                                      UUID createdBy, List<SalesInvoiceLineSpec> lineSpecs) {
        Objects.requireNonNull(lineSpecs, "lineSpecs");
        if (lineSpecs.isEmpty()) {
            throw new IllegalArgumentException("a sales invoice needs at least one line");
        }
        SalesInvoice invoice = new SalesInvoice(organizationId, locationId, orgUnitId, customerId, invoiceNo,
                occurredAt, memo, createdBy);

        int lineNo = 1;
        for (SalesInvoiceLineSpec spec : lineSpecs) {
            BigDecimal remaining = spec.deliveryLineQuantity().subtract(spec.alreadyBilledOnDeliveryLine());
            if (spec.quantity().compareTo(remaining) > 0) {
                throw new DomainException(INVOICE_EXCEEDS_DELIVERY,
                        "line " + lineNo + ": delivery line has " + remaining + " left unbilled, "
                                + "this invoice requests " + spec.quantity(),
                        Map.of("deliveredQuantity", spec.deliveryLineQuantity(),
                                "alreadyBilled", spec.alreadyBilledOnDeliveryLine(),
                                "requested", spec.quantity()));
            }
            BigDecimal lineTotal = spec.quotedLineTotal() != null ? spec.quotedLineTotal()
                    : spec.quantity().multiply(spec.unitPrice()).setScale(Money.SCALE, RoundingMode.HALF_UP);
            invoice.lines.add(new SalesInvoiceLine(invoice, spec.deliveryLineId(), lineNo++,
                    spec.quantity(), spec.unitPrice(), lineTotal));
        }
        return invoice;
    }

    /** The amount this invoice posts to AR — the sum of its stored line totals, each already at
     *  money scale. */
    public BigDecimal postedTotal() {
        return total().setScale(Money.SCALE, RoundingMode.HALF_UP);
    }

    /** Nothing owed — {@link #postedTotal()} is zero, so no AR entry is posted and no receipt can
     *  settle it. The one test every caller uses (posting, the receipt refusal, quick sale), so an
     *  unrounded total that rounds away can never be "free" to one and "payable" to another. */
    public boolean isFree() {
        return postedTotal().signum() == 0;
    }

    public BigDecimal total() {
        return lines.stream().map(SalesInvoiceLine::getLineTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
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

    public String getInvoiceNo() {
        return invoiceNo;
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

    public List<SalesInvoiceLine> getLines() {
        return List.copyOf(lines);
    }

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof SalesInvoice that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return SalesInvoice.class.hashCode();
    }

    /** One line to build into a new {@link SalesInvoice} — {@code deliveryLineQuantity}/
     *  {@code alreadyBilledOnDeliveryLine} are resolved by the service from the locked
     *  {@code DeliveryLine} and its prior invoice lines, cross-aggregate.
     *
     *  <p>{@code quotedLineTotal} is set when the line is priced from its order line's quote
     *  ({@code SalesOrderLine.amountFor}) and used as-is; when null, the caller named its own
     *  {@code unitPrice} and the line bills {@code quantity x unitPrice}, rounded once. */
    public record SalesInvoiceLineSpec(
            UUID deliveryLineId, BigDecimal quantity, BigDecimal unitPrice, BigDecimal quotedLineTotal,
            BigDecimal deliveryLineQuantity, BigDecimal alreadyBilledOnDeliveryLine) {
    }
}
