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
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.oakebase.purchasing.internal.error.PurchasingError.INVOICE_COST_MISMATCH;
import static com.oakebase.purchasing.internal.error.PurchasingError.INVOICE_EXCEEDS_RECEIPT;

/**
 * A supplier's bill against one or more {@code GoodsReceipt} lines — append-only, {@code
 * journal_entry}'s shape. Every line's {@code unitCost} must equal its referenced
 * {@code GoodsReceiptLine}'s own {@code unitCost} exactly (plan 12's "Why": what makes {@code GRNI}
 * provably net to zero for a fully matched pair — a real price change is a new document, never
 * smuggled in here), and its quantity may not exceed what that GRN line still has unbilled.
 *
 * <p>Every {@code unit_cost} this module stores or compares is net of VAT, always — VAT is simply
 * {@code netAmount * taxRate / 100}, {@code taxRate}/{@code priceInclusive} snapshotted at document
 * date (spec §9.7). The service, not this aggregate, decides whether to post a VAT line at all
 * (gated on the supplier holding a BIN) — this aggregate always computes the figure; the caller
 * chooses whether to use it.
 */
@Entity
@Table(name = "supplier_invoice", schema = "purchasing")
public class SupplierInvoice {

    private static final int MONEY_SCALE = 4;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "branch_id", nullable = false, updatable = false)
    private UUID branchId;

    @Column(name = "supplier_id", nullable = false, updatable = false)
    private UUID supplierId;

    @Column(name = "invoice_no", nullable = false, length = 30, updatable = false)
    private String invoiceNo;

    @Column(name = "supplier_invoice_no", nullable = false, length = 50, updatable = false)
    private String supplierInvoiceNo;

    @Column(name = "invoice_date", nullable = false, updatable = false)
    private LocalDate invoiceDate;

    @Column(name = "due_date", nullable = false, updatable = false)
    private LocalDate dueDate;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "memo", length = 500, updatable = false)
    private String memo;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @OneToMany(mappedBy = "supplierInvoice", cascade = CascadeType.ALL)
    @OrderBy("lineNo ASC")
    private List<SupplierInvoiceLine> lines = new ArrayList<>();

    protected SupplierInvoice() {
    }

    private SupplierInvoice(UUID organizationId, UUID branchId, UUID supplierId, String invoiceNo,
                            String supplierInvoiceNo, LocalDate invoiceDate, LocalDate dueDate,
                            Instant occurredAt, String memo, UUID createdBy) {
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.branchId = Objects.requireNonNull(branchId, "branchId");
        this.supplierId = Objects.requireNonNull(supplierId, "supplierId");
        this.invoiceNo = Objects.requireNonNull(invoiceNo, "invoiceNo");
        this.supplierInvoiceNo = Objects.requireNonNull(supplierInvoiceNo, "supplierInvoiceNo");
        this.invoiceDate = Objects.requireNonNull(invoiceDate, "invoiceDate");
        this.dueDate = Objects.requireNonNull(dueDate, "dueDate");
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        this.memo = memo;
        this.createdBy = createdBy;
    }

    public static SupplierInvoice record(UUID organizationId, UUID branchId, UUID supplierId,
                                         String invoiceNo, String supplierInvoiceNo,
                                         LocalDate invoiceDate, LocalDate dueDate, Instant occurredAt,
                                         String memo, UUID createdBy,
                                         List<SupplierInvoiceLineSpec> lineSpecs) {
        Objects.requireNonNull(lineSpecs, "lineSpecs");
        if (lineSpecs.isEmpty()) {
            throw new IllegalArgumentException("a supplier invoice needs at least one line");
        }
        SupplierInvoice invoice = new SupplierInvoice(organizationId, branchId, supplierId,
                invoiceNo, supplierInvoiceNo, invoiceDate, dueDate, occurredAt, memo, createdBy);

        int lineNo = 1;
        for (SupplierInvoiceLineSpec spec : lineSpecs) {
            if (spec.unitCost().compareTo(spec.grnLineUnitCost()) != 0) {
                throw new DomainException(INVOICE_COST_MISMATCH,
                        "line " + lineNo + ": invoice unit cost " + spec.unitCost()
                                + " does not match GRN line unit cost " + spec.grnLineUnitCost(),
                        Map.of("grnUnitCost", spec.grnLineUnitCost(), "invoiceUnitCost", spec.unitCost()));
            }
            BigDecimal remaining = spec.grnLineQuantity().subtract(spec.alreadyBilledOnGrnLine());
            if (spec.quantity().compareTo(remaining) > 0) {
                throw new DomainException(INVOICE_EXCEEDS_RECEIPT,
                        "line " + lineNo + ": GRN line has " + remaining + " left unbilled, "
                                + "this invoice requests " + spec.quantity(),
                        Map.of("receivedQuantity", spec.grnLineQuantity(),
                                "alreadyBilled", spec.alreadyBilledOnGrnLine(),
                                "requested", spec.quantity()));
            }
            BigDecimal netAmount = spec.quantity().multiply(spec.unitCost());
            BigDecimal taxAmount = netAmount.multiply(spec.taxRate())
                    .divide(HUNDRED, MONEY_SCALE, RoundingMode.HALF_UP);
            invoice.lines.add(new SupplierInvoiceLine(invoice, spec.goodsReceiptLineId(), lineNo++,
                    spec.quantity(), spec.unitCost(), spec.taxCodeId(), spec.taxRate(),
                    spec.priceInclusive(), taxAmount));
        }
        return invoice;
    }

    public BigDecimal netTotal() {
        return lines.stream().map(SupplierInvoiceLine::getNetAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal taxTotal() {
        return lines.stream().map(SupplierInvoiceLine::getTaxAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public UUID getId() {
        return id;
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

    public String getInvoiceNo() {
        return invoiceNo;
    }

    public String getSupplierInvoiceNo() {
        return supplierInvoiceNo;
    }

    public LocalDate getInvoiceDate() {
        return invoiceDate;
    }

    public LocalDate getDueDate() {
        return dueDate;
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

    public List<SupplierInvoiceLine> getLines() {
        return List.copyOf(lines);
    }

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof SupplierInvoice that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return SupplierInvoice.class.hashCode();
    }

    /** One line to build into a new {@link SupplierInvoice} — {@code grnLineQuantity}/
     *  {@code grnLineUnitCost}/{@code alreadyBilledOnGrnLine} are resolved by the service from the
     *  locked {@code GoodsReceiptLine} and its prior invoice lines, cross-aggregate. */
    public record SupplierInvoiceLineSpec(
            UUID goodsReceiptLineId, BigDecimal quantity, BigDecimal unitCost, UUID taxCodeId,
            BigDecimal taxRate, boolean priceInclusive,
            BigDecimal grnLineQuantity, BigDecimal grnLineUnitCost, BigDecimal alreadyBilledOnGrnLine) {
    }
}
