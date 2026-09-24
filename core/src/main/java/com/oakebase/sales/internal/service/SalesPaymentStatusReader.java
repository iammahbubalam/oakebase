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
 * <p>Takes a raw {@code sourceDocType} string rather than {@code PaidDocumentType} — this class only
 * ever summarizes one document type per call site ({@code "SALES_INVOICE"}), so there is nothing
 * for the enum to disambiguate here even though it exists (module-auditor, third pass: this javadoc
 * previously claimed the enum didn't exist yet; {@code sales.api.type.PaidDocumentType} does, used
 * by {@code CustomerReceiptService} to say which kind of document a receipt pays).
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
        // Settled is checked first so a zero-total document (nothing owed, nothing paid) reads PAID.
        PaymentStatus status = outstanding.signum() <= 0 ? PaymentStatus.PAID
                : amountPaid.signum() == 0 ? PaymentStatus.UNPAID : PaymentStatus.PARTIALLY_PAID;
        return new PaymentSummary(status, outstanding);
    }

    record PaymentSummary(PaymentStatus status, BigDecimal amountOutstanding) {
    }
}
