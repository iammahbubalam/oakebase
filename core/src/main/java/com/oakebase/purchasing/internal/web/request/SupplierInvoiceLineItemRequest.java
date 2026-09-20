package com.oakebase.purchasing.internal.web.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.util.UUID;

/** @param unitCost validated (not trusted) against the referenced goods receipt line's own cost —
 *                  refused on any mismatch. Omit {@code taxCodeId} for a non-vatable line. */
public record SupplierInvoiceLineItemRequest(
        @NotNull UUID goodsReceiptLineId,
        @NotNull @Positive @Digits(integer = 13, fraction = 6) BigDecimal quantity,
        @NotNull @Positive @Digits(integer = 15, fraction = 4) BigDecimal unitCost,
        UUID taxCodeId) {
}
