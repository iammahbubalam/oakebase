package com.oakebase.purchasing.internal.web.response;

import com.oakebase.accounting.api.type.OpenItemSide;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One thing the business owes a supplier, or has paid ahead, that is not yet fully matched.
 *
 * @param documentType the document's type as its module names it (SUPPLIER_INVOICE, DIRECT_PURCHASE, PAYMENT, or a manual entry's)
 * @param documentNo   the bill's or payment's number; null for any other kind of document - {@code entryNo} then identifies it
 * @param side         BILL (the business owes it) or SETTLEMENT (money paid, not yet applied)
 * @param dueOn        when it falls due, if the document said; null otherwise
 * @param open         what is left after the matches in force; more than zero
 */
public record SupplierOpenItemResponse(String documentType, UUID documentId, @Nullable String documentNo, String entryNo,
                                       Instant occurredAt, @Nullable LocalDate dueOn, OpenItemSide side, BigDecimal amount,
                                       BigDecimal open) {
}
