package com.oakebase.purchasing.internal.service;

import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.view.AllocationView;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.accounting.api.view.JournalLineView;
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
 */
@Component
class PaymentStatusReader {

    private final LedgerQuery ledger;
    private final RequiredAccounts requiredAccounts;

    PaymentStatusReader(LedgerQuery ledger, RequiredAccounts requiredAccounts) {
        this.ledger = ledger;
        this.requiredAccounts = requiredAccounts;
    }

    PaymentSummary summarize(UUID organizationId, PaidDocumentType documentType, UUID documentId,
                             UUID supplierId, BigDecimal totalAmount) {
        UUID apAccount = requiredAccounts.require(organizationId, AccountRole.AP_CONTROL);
        BigDecimal amountPaid = BigDecimal.ZERO;
        for (JournalEntryView entry : ledger.entriesForDocument(documentType.name(), documentId)) {
            for (JournalLineView line : entry.lines()) {
                if (apAccount.equals(line.accountId()) && supplierId.equals(line.supplierId())
                        && line.credit().signum() > 0) {
                    for (AllocationView allocation : ledger.allocationsFor(entry.id())) {
                        amountPaid = amountPaid.add(allocation.amount());
                    }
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
