package com.oakebase.purchasing.internal.web.response;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One row of plan 13's supplier statement — either a purchase ({@code documentType}
 * {@code "SUPPLIER_INVOICE"}/{@code "DIRECT_PURCHASE"}, with what's still outstanding on it) or a
 * payment ({@code documentType} {@code "PAYMENT"}, with which purchase it settled).
 */
public record SupplierStatementLineResponse(
        Instant occurredAt, String documentType, UUID documentId, String reference,
        BigDecimal amount, @Nullable BigDecimal amountOutstanding, @Nullable String settledDocumentType,
        @Nullable UUID settledDocumentId, BigDecimal runningBalance) {
}
