package com.oakebase.sales.internal.web.view;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One row of plan 14's customer statement — either a sale ({@code documentType}
 * {@code "SALES_INVOICE"}, with what's still outstanding on it) or a receipt ({@code documentType}
 * {@code "RECEIPT"}, with which sale it settled).
 */
public record CustomerStatementLineResponse(
        Instant occurredAt, String documentType, UUID documentId, String reference,
        BigDecimal amount, @Nullable BigDecimal amountOutstanding, @Nullable String settledDocumentType,
        @Nullable UUID settledDocumentId, BigDecimal runningBalance) {
}
