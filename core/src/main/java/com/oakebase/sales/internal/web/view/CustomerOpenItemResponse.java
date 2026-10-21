package com.oakebase.sales.internal.web.view;

import com.oakebase.accounting.api.type.OpenItemSide;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One thing a customer owes or has paid that is not yet fully matched.
 *
 * @param documentType the document's type as its module names it (SALES_INVOICE, RECEIPT, or a manual entry's type)
 * @param documentNo   the invoice's or receipt's number; null for any other kind of document - {@code entryNo} then identifies it
 * @param side         BILL (the customer owes it) or SETTLEMENT (money received, not yet applied)
 * @param dueOn        when it falls due, if the document said; null otherwise
 * @param open         what is left after the matches in force; more than zero
 */
public record CustomerOpenItemResponse(String documentType, UUID documentId, @Nullable String documentNo, String entryNo,
                                       Instant occurredAt, @Nullable LocalDate dueOn, OpenItemSide side, BigDecimal amount,
                                       BigDecimal open) {
}
