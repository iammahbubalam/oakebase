package com.oakebase.purchasing.internal.web.response;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One match in force on a payment: this much of it settled that bill.
 *
 * @param id           the match - what the unapply call takes
 * @param documentType the settled document's type (SUPPLIER_INVOICE or DIRECT_PURCHASE)
 * @param documentId   the settled document
 * @param documentNo   its number
 */
public record PaymentAllocationResponse(UUID id, String documentType, UUID documentId, @Nullable String documentNo,
                                        BigDecimal amount, Instant allocatedAt) {
}
