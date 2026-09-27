package com.oakebase.accounting.api.view;

import org.jspecify.annotations.Nullable;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A posted journal entry and its lines, as seen from outside the module. No {@code version} — the
 * entry is append-only and never changes, so there is nothing to lock against.
 */
public record JournalEntryView(
        UUID id,
        String entryNo,
        UUID organizationId,
        @Nullable UUID branchId,
        UUID fiscalPeriodId,
        Instant occurredAt,
        String sourceDocType,
        @Nullable UUID sourceDocId,
        /* Set only on a {@code REVERSAL} entry — the entry it reverses. */
        @Nullable UUID reversalOfId,
        @Nullable String memo,
        Instant createdAt,
        List<JournalLineView> lines) {
}
