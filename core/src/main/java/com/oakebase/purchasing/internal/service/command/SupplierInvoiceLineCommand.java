package com.oakebase.purchasing.internal.service.command;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * {@code unitCost} is validated (not trusted) against the referenced {@code GoodsReceiptLine}'s own
 * cost — refused on any mismatch (plan 12's "Why"). {@code taxCodeId} resolves the rate/inclusive
 * flag the service snapshots; the rate itself is never caller-supplied.
 */
public record SupplierInvoiceLineCommand(
        UUID goodsReceiptLineId, BigDecimal quantity, BigDecimal unitCost, UUID taxCodeId) {
}
