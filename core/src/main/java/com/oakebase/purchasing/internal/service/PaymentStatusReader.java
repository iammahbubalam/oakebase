package com.oakebase.purchasing.internal.service;

import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.view.AllocationView;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.purchasing.api.type.PaidDocumentType;
import com.oakebase.purchasing.api.type.PaymentStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Plan 13's {@code paymentStatus}/{@code amountOutstanding} for a {@code SupplierInvoice} or
 * {@code DirectPurchase} — always computed live from {@code accounting.payment_allocation} via
 * {@link LedgerQuery}, never stored on the purchasing side (a stored balance is rule 1's own
 * forbidden shape).
 *
 * <p>Matches a qualifying line by {@code supplierId} tag alone, the same way
 * {@code SupplierPaymentService.resolvePaidDocument} narrows to "the AP line" — deliberately
 * <strong>not</strong> by resolving the organization's current {@code AP_CONTROL} account and
 * comparing account ids (module-auditor: that made a routine, read-only status check throw
 * {@code REQUIRED_ACCOUNT_NOT_CONFIGURED} the moment an accountant archives or remaps the role,
 * which is exactly when someone most needs to read a historical document). A document's own posted
 * entry already says everything this needs; it does not require asking what the chart of accounts
 * looks like today.
 */
@Component
class PaymentStatusReader {

    private final LedgerQuery ledger;

    PaymentStatusReader(LedgerQuery ledger) {
        this.ledger = ledger;
    }

    PaymentSummary summarize(PaidDocumentType documentType, UUID documentId, UUID supplierId,
                             BigDecimal totalAmount) {
        BigDecimal amountPaid = BigDecimal.ZERO;
        for (JournalEntryView entry : ledger.entriesForDocument(documentType.name(), documentId)) {
            // module-auditor: sum allocations once per qualifying ENTRY, not once per qualifying
            // LINE — the original nested loop re-added the entry's whole allocation total for every
            // matching line, double-counting the instant an entry ever carried more than one.
            boolean qualifies = entry.lines().stream()
                    .anyMatch(line -> supplierId.equals(line.supplierId()) && line.credit().signum() > 0);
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
