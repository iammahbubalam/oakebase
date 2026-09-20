package com.oakebase.purchasing.internal.service.command;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * The product is derived from the referenced PO line by the service, not accepted here — a GRN
 * line cannot claim a different product than the PO line it's against.
 *
 * @param uomId   the unit THIS delivery is being recorded in — may differ from the PO line's own
 *                ordering unit (what the supplier's challan actually says); converted to the
 *                product's base unit by the service.
 * @param batchNo {@code null} on a batch-tracked product derives a day-lot from the GRN's
 *                {@code occurredAt} — nobody has to type one every morning for raw milk.
 */
public record GoodsReceiptLineCommand(
        UUID purchaseOrderLineId, UUID uomId, BigDecimal quantity, BigDecimal unitCost,
        String batchNo, LocalDate manufacturedOn, LocalDate expiresOn) {
}
