package com.oakebase.accounting.internal.web.request;

import jakarta.validation.constraints.NotNull;

import java.time.Instant;

/** The reversing entry's own posting date — it must land in an open fiscal period. */
public record ReverseJournalEntryRequest(@NotNull Instant occurredAt) {
}
