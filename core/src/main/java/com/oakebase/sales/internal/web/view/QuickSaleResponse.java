package com.oakebase.sales.internal.web.view;

import org.jspecify.annotations.Nullable;

/**
 * One instant sale's full result — every document {@code QuickSaleService} created, still fully
 * independent and separately reportable (plan 14's own "Why": a document must never silently
 * self-settle, so a receipt is always its own explicit act, never a flag on the invoice). {@code
 * receipt} is {@code null} when the sale was left unpaid.
 */
public record QuickSaleResponse(
        SalesOrderResponse order, DeliveryResponse delivery, SalesInvoiceResponse invoice,
        @Nullable CustomerReceiptResponse receipt) {
}
