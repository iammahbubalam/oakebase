package com.oakebase.accounting.api.view;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One row of a customer statement (plan 14) — either a sale (a {@code SALES_INVOICE} entry debiting
 * AR_CONTROL) or a receipt (a {@code RECEIPT} entry crediting it). Mirrors
 * {@code SupplierStatementLine} field-for-field.
 *
 * @param documentType         {@code "SALES_INVOICE"} or {@code "RECEIPT"}
 * @param amount                the sale total, or the receipt amount
 * @param amountOutstanding     sale rows only — what's still owed on it; {@code null} for a receipt
 *                              row
 * @param settledDocumentType   receipt rows only — which sale this receipt settled; {@code null}
 *                              for a sale row

 * @param runningBalance        what the customer owes after this row, counted from the customer's
 *                              first document whatever date range was asked for: sales add,
 *                              receipts subtract; positive means they owe us
 */
public record CustomerStatementLine(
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
