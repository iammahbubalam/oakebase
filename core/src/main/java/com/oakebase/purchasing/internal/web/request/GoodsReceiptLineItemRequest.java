package com.oakebase.purchasing.internal.web.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * @param uomId    the unit THIS delivery is recorded in — may differ from the PO line's own
 *                 ordering unit; converted to the product's base unit by the service.
 * @param batchNo  omit on a batch-tracked product to derive a day-lot from the receipt's own
 *                 {@code occurredAt} — nobody has to type one every morning for raw milk.
 */
public record GoodsReceiptLineItemRequest(
        @NotNull UUID purchaseOrderLineId,
        @NotNull UUID uomId,
        @NotNull @Positive @Digits(integer = 13, fraction = 6) BigDecimal quantity,
        @NotNull @Positive @Digits(integer = 15, fraction = 4) BigDecimal unitCost,
        @Size(max = 60) String batchNo,
        LocalDate manufacturedOn,
        LocalDate expiresOn) {
}
