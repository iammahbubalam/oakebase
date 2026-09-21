package com.oakebase.accounting.internal.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One payment settling one invoice, by amount — the fact `payment_allocation` was built to record
 * (spec §9.5) and that plan 12 deliberately left unwritten until a real caller existed. Append-only,
 * {@code journal_entry}'s shape: no {@code AuditableEntity}, no setter, no {@code update}. There is
 * no un-allocate — a mis-recorded payment is a manual accounting fix, the same as {@code
 * SupplierInvoice} already having no reverse path.
 *
 * <p>References {@code journal_entry} ids on both sides, never a purchasing/sales document id
 * directly (rule 4) — this is why the same mechanism will serve a future AR side (a customer
 * receipt settling a sales invoice) without any schema change: this table has never known what a
 * "supplier" or a "purchase order" is.
 */
@Entity
@Table(name = "payment_allocation", schema = "accounting")
public class PaymentAllocation {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "payment_journal_entry_id", nullable = false, updatable = false)
    private UUID paymentJournalEntryId;

    @Column(name = "invoice_journal_entry_id", nullable = false, updatable = false)
    private UUID invoiceJournalEntryId;

    @Column(name = "amount", nullable = false, updatable = false)
    private BigDecimal amount;

    @Column(name = "currency_code", nullable = false, length = 3, updatable = false)
    private String currencyCode;

    @CreationTimestamp
    @Column(name = "allocated_at", nullable = false, updatable = false)
    private Instant allocatedAt;

    @Column(name = "allocated_by", updatable = false)
    private UUID allocatedBy;

    protected PaymentAllocation() {
    }

    private PaymentAllocation(UUID paymentJournalEntryId, UUID invoiceJournalEntryId,
                              BigDecimal amount, UUID allocatedBy) {
        this.paymentJournalEntryId = Objects.requireNonNull(paymentJournalEntryId, "paymentJournalEntryId");
        this.invoiceJournalEntryId = Objects.requireNonNull(invoiceJournalEntryId, "invoiceJournalEntryId");
        if (paymentJournalEntryId.equals(invoiceJournalEntryId)) {
            throw new IllegalArgumentException("a payment cannot settle itself");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        this.amount = amount;
        this.currencyCode = "BDT";
        this.allocatedBy = allocatedBy;
    }

    public static PaymentAllocation allocate(UUID paymentJournalEntryId, UUID invoiceJournalEntryId,
                                             BigDecimal amount, UUID allocatedBy) {
        return new PaymentAllocation(paymentJournalEntryId, invoiceJournalEntryId, amount, allocatedBy);
    }

    public UUID getId() {
        return id;
    }

    public UUID getPaymentJournalEntryId() {
        return paymentJournalEntryId;
    }

    public UUID getInvoiceJournalEntryId() {
        return invoiceJournalEntryId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrencyCode() {
        return currencyCode;
    }

    public Instant getAllocatedAt() {
        return allocatedAt;
    }

    public UUID getAllocatedBy() {
        return allocatedBy;
    }

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof PaymentAllocation that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return PaymentAllocation.class.hashCode();
    }
}
