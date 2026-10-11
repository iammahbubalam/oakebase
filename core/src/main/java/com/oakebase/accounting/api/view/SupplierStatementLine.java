package com.oakebase.accounting.api.view;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One row of a supplier statement (plan 13) — either a purchase (a {@code SUPPLIER_INVOICE} or
 * {@code DIRECT_PURCHASE} entry crediting AP_CONTROL) or a payment (an entry debiting it).
 *
 * @param documentType         {@code "SUPPLIER_INVOICE"}, {@code "DIRECT_PURCHASE"}, or
 *                              {@code "PAYMENT"}
 * @param amount                the purchase total, or the payment amount
 * @param amountOutstanding     purchase rows only — what's still owed on it; {@code null} for a
 *                              payment row
 * @param settledDocumentType   payment rows only — which purchase this payment settled;
 *                              {@code null} for a purchase row

 * @param runningBalance        what is owed to the supplier after this row, counted from the
 *                              supplier's first document whatever date range was asked for:
 *                              purchases add, payments subtract; positive means we owe them. It
 *                              adds up over the rows the statement shows, in their order
 */
public record SupplierStatementLine(
        Instant occurredAt,
        String documentType,
        UUID documentId,
        String reference,
        BigDecimal amount,
        BigDecimal amountOutstanding,
        String settledDocumentType,
        UUID settledDocumentId,
        BigDecimal runningBalance) {
}
