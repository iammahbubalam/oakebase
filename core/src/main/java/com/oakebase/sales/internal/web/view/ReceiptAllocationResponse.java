package com.oakebase.sales.internal.web.view;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One match in force on a receipt: this much of it settled that document.
 *
 * @param id           the match - what the unapply call takes
 * @param documentType the settled document's type (SALES_INVOICE for everything a receipt can name today)
 * @param documentId   the settled document
 * @param documentNo   its number, when it is a sales invoice
 */
public record ReceiptAllocationResponse(UUID id, String documentType, UUID documentId, @Nullable String documentNo,
                                        BigDecimal amount, Instant allocatedAt) {
}
