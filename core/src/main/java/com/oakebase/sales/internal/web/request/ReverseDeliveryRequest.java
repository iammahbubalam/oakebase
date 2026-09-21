package com.oakebase.sales.internal.web.request;

import jakarta.validation.constraints.NotNull;

import java.time.Instant;

/** @param occurredAt when the correction happened in the business (rule 9) — never assumed to be
 *                     "now". Same contract as {@code ReverseGoodsReceiptRequest}. */
public record ReverseDeliveryRequest(@NotNull Instant occurredAt) {
}
