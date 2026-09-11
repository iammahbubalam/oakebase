package com.oakebase.accounting.api.view;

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
        UUID branchId,
        UUID fiscalPeriodId,
        Instant occurredAt,
        String sourceDocType,
        UUID sourceDocId,
        /** Set only on a {@code REVERSAL} entry — the entry it reverses. */
        UUID reversalOfId,
        String memo,
        Instant createdAt,
        List<JournalLineView> lines) {
}
