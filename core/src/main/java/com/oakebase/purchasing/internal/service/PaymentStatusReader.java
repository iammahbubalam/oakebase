package com.oakebase.purchasing.internal.service;

import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.purchasing.api.type.PaidDocumentType;
import com.oakebase.purchasing.api.type.PaymentStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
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

    PaymentSummary summarize(PaidDocumentType documentType, UUID documentId, BigDecimal totalAmount) {
        return summarizeAll(documentType, Map.of(documentId, totalAmount)).get(documentId);
    }

    /**
     * Payment status for a whole page of documents with one ledger read (core plan 18e) —
     * {@code LedgerQuery.amountsPaid}, the sum of allocations against each document's entries.
     * Allocations only ever land on the supplier's own AP line (the allocation service checks it),
     * so no per-line supplier test is needed here; the single-document form above is this with one
     * entry, so every existing payment-status test exercises this path.
     */
    Map<UUID, PaymentSummary> summarizeAll(PaidDocumentType documentType, Map<UUID, BigDecimal> totalsByDocument) {
        Map<UUID, BigDecimal> paid = ledger.amountsPaid(documentType.name(), totalsByDocument.keySet());
        Map<UUID, PaymentSummary> summaries = new HashMap<>();
        totalsByDocument.forEach((documentId, total) ->
                summaries.put(documentId, summaryOf(total, paid.getOrDefault(documentId, BigDecimal.ZERO))));
        return summaries;
    }

    private static PaymentSummary summaryOf(BigDecimal totalAmount, BigDecimal amountPaid) {
        BigDecimal outstanding = totalAmount.subtract(amountPaid);
        PaymentStatus status = amountPaid.signum() == 0 ? PaymentStatus.UNPAID
                : outstanding.signum() <= 0 ? PaymentStatus.PAID : PaymentStatus.PARTIALLY_PAID;
        return new PaymentSummary(status, outstanding);
    }

    record PaymentSummary(PaymentStatus status, BigDecimal amountOutstanding) {
    }
}
