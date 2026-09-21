package com.oakebase.sales.internal.service;

import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.view.AllocationView;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.sales.api.type.PaymentStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Plan 14's {@code paymentStatus}/{@code amountOutstanding} for a {@code SalesInvoice} — always
 * computed live from {@code accounting.payment_allocation} via {@link LedgerQuery}, never stored on
 * the sales side (a stored balance is rule 1's own forbidden shape). Mirrors
 * {@code purchasing.PaymentStatusReader} exactly, AR's debit-normal side standing in for AP's
 * credit-normal one. Named {@code SalesPaymentStatusReader}, not the bare {@code PaymentStatusReader}
 * its {@code purchasing} twin uses — same bean-name-collision reasoning as
 * {@code SalesRequiredAccounts}.
 *
 * <p>Takes a raw {@code sourceDocType} string rather than an enum — unlike {@code purchasing}, this
 * module has only one payable document type so far ({@code SalesInvoice}); a {@code PaidDocumentType}
 * enum arrives with {@code CustomerReceipt}, once there is more than one value to name.
 */
@Component
class SalesPaymentStatusReader {

    private final LedgerQuery ledger;

    SalesPaymentStatusReader(LedgerQuery ledger) {
        this.ledger = ledger;
    }

    PaymentSummary summarize(String sourceDocType, UUID documentId, UUID customerId, BigDecimal totalAmount) {
        BigDecimal amountPaid = BigDecimal.ZERO;
        for (JournalEntryView entry : ledger.entriesForDocument(sourceDocType, documentId)) {
            boolean qualifies = entry.lines().stream()
                    .anyMatch(line -> customerId.equals(line.customerId()) && line.debit().signum() > 0);
            if (qualifies) {
                for (AllocationView allocation : ledger.allocationsFor(entry.id())) {
                    amountPaid = amountPaid.add(allocation.amount());
                }
            }
        }
        BigDecimal outstanding = totalAmount.subtract(amountPaid);
        PaymentStatus status = amountPaid.signum() == 0 ? PaymentStatus.UNPAID
                : outstanding.signum() <= 0 ? PaymentStatus.PAID : PaymentStatus.PARTIALLY_PAID;
        return new PaymentSummary(status, outstanding);
    }

    record PaymentSummary(PaymentStatus status, BigDecimal amountOutstanding) {
    }
}
