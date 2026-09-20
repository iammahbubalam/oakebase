package com.oakebase.purchasing.internal.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One line of a {@link SupplierInvoice}. Append-only, like its parent.
 *
 * <p>{@code unitCost} is validated against its {@code goodsReceiptLine}'s own {@code unitCost} in
 * {@link SupplierInvoice#record} — refused on any mismatch — so {@code GRNI} provably nets to zero
 * for a fully matched pair. {@code taxRate}/{@code priceInclusive} are snapshotted at document date
 * (spec §9.7), never re-derived from {@code catalog.tax_code}'s live, mutable rate later.
 */
@Entity
@Table(name = "supplier_invoice_line", schema = "purchasing")
public class SupplierInvoiceLine {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "supplier_invoice_id", nullable = false, updatable = false)
    private SupplierInvoice supplierInvoice;

    @Column(name = "goods_receipt_line_id", nullable = false, updatable = false)
    private UUID goodsReceiptLineId;

    @Column(name = "line_no", nullable = false, updatable = false)
    private short lineNo;

    @Column(name = "quantity", nullable = false, updatable = false)
    private BigDecimal quantity;

    @Column(name = "unit_cost", nullable = false, updatable = false)
    private BigDecimal unitCost;

    @Column(name = "tax_code_id", updatable = false)
    private UUID taxCodeId;

    @Column(name = "tax_rate", nullable = false, updatable = false)
    private BigDecimal taxRate;

    @Column(name = "price_inclusive", nullable = false, updatable = false)
    private boolean priceInclusive;

    @Column(name = "tax_amount", nullable = false, updatable = false)
    private BigDecimal taxAmount;

    protected SupplierInvoiceLine() {
    }

    SupplierInvoiceLine(SupplierInvoice supplierInvoice, UUID goodsReceiptLineId, int lineNo,
                        BigDecimal quantity, BigDecimal unitCost, UUID taxCodeId,
                        BigDecimal taxRate, boolean priceInclusive, BigDecimal taxAmount) {
        this.supplierInvoice = supplierInvoice;
        this.goodsReceiptLineId = goodsReceiptLineId;
        this.lineNo = (short) lineNo;
        this.quantity = quantity;
        this.unitCost = unitCost;
        this.taxCodeId = taxCodeId;
        this.taxRate = taxRate;
        this.priceInclusive = priceInclusive;
        this.taxAmount = taxAmount;
    }

    public UUID getId() {
        return id;
    }

    public UUID getGoodsReceiptLineId() {
        return goodsReceiptLineId;
    }

    public short getLineNo() {
        return lineNo;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public BigDecimal getUnitCost() {
        return unitCost;
    }

    public UUID getTaxCodeId() {
        return taxCodeId;
    }

    public BigDecimal getTaxRate() {
        return taxRate;
    }

    public boolean isPriceInclusive() {
        return priceInclusive;
    }

    public BigDecimal getTaxAmount() {
        return taxAmount;
    }

    public BigDecimal getNetAmount() {
        return quantity.multiply(unitCost);
    }

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof SupplierInvoiceLine that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return SupplierInvoiceLine.class.hashCode();
    }
}
