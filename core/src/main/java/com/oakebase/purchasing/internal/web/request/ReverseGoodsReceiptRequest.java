package com.oakebase.purchasing.internal.web.request;

import jakarta.validation.constraints.NotNull;

import java.time.Instant;

/** @param occurredAt when the correction happened in the business (rule 9) — never assumed to be
 *                     "now", since a receipt mis-keyed last week is often corrected today but
 *                     belongs, for reporting and period-close purposes, in the period it actually
 *                     happened in. Same contract as {@code ReverseJournalEntryRequest}. */
public record ReverseGoodsReceiptRequest(@NotNull Instant occurredAt) {
}
