package com.oakebase.sales.internal.domain;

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
 * One line of a {@link SalesInvoice}. Append-only, like its parent. {@code unitPrice} is the sale
 * price the customer is billed — independent of {@code deliveryLineId}'s own {@code unitCost} (the
 * moving-average cost that drove {@code Delivery}'s COGS posting); the two are never compared, the
 * same separation {@code SalesOrderLine.unitPrice} already keeps from {@code SalesOrderLine}'s own
 * cost-free existence. Only {@code quantity} is validated against the referenced delivery line, in
 * {@link SalesInvoice#record}.
 */
@Entity
@Table(name = "sales_invoice_line", schema = "sales")
public class SalesInvoiceLine {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sales_invoice_id", nullable = false, updatable = false)
    private SalesInvoice salesInvoice;

    @Column(name = "delivery_line_id", nullable = false, updatable = false)
    private UUID deliveryLineId;

    @Column(name = "line_no", nullable = false, updatable = false)
    private short lineNo;

    @Column(name = "quantity", nullable = false, updatable = false)
    private BigDecimal quantity;

    @Column(name = "unit_price", nullable = false, updatable = false)
    private BigDecimal unitPrice;

    /** What this line bills — stored once and summed, never re-derived (plan 15). */
    @Column(name = "line_total", nullable = false, updatable = false)
    private BigDecimal lineTotal;

    protected SalesInvoiceLine() {
    }

    SalesInvoiceLine(SalesInvoice salesInvoice, UUID deliveryLineId, int lineNo, BigDecimal quantity,
                     BigDecimal unitPrice, BigDecimal lineTotal) {
        this.salesInvoice = salesInvoice;
        this.deliveryLineId = deliveryLineId;
        this.lineNo = (short) lineNo;
        this.quantity = Amounts.requirePositive(quantity, "quantity");
        this.unitPrice = Amounts.requireNonNegative(unitPrice, "unitPrice");
        this.lineTotal = Amounts.requireNonNegative(lineTotal, "lineTotal");
    }

    public UUID getId() {
        return id;
    }

    public UUID getDeliveryLineId() {
        return deliveryLineId;
    }

    public short getLineNo() {
        return lineNo;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public BigDecimal getLineTotal() {
        return lineTotal;
    }

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof SalesInvoiceLine that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return SalesInvoiceLine.class.hashCode();
    }
}
