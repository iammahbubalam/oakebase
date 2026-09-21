package com.oakebase.accounting.api.view;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One payment settling one invoice, by amount. */
public record AllocationView(
        UUID id,
        UUID paymentJournalEntryId,
        UUID invoiceJournalEntryId,
        BigDecimal amount,
        Instant allocatedAt) {
}
