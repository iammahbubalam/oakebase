package com.oakebase.accounting.api.view;

import com.oakebase.accounting.api.type.JournalEntryKind;
import org.jspecify.annotations.Nullable;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A posted journal entry and its lines, as seen from outside the module. No {@code version} — the
 * entry is append-only and never changes, so there is nothing to lock against. Location and org unit
 * are on the lines, not here: they are the dimensions profit and cost are summed by (core plan 25).
 */
public record JournalEntryView(
        UUID id,
        String entryNo,
        UUID organizationId,
        UUID fiscalPeriodId,
        Instant occurredAt,
        String sourceDocType,
        /* NORMAL, or OPENING for an entry that loads a position the business already had (core plan 43, X0). */
        JournalEntryKind entryKind,
        @Nullable UUID sourceDocId,
        /* Set only on a {@code REVERSAL} entry — the entry it reverses. */
        @Nullable UUID reversalOfId,
        @Nullable String memo,
        Instant createdAt,
        /* Who posted it - the signed-in principal's id, {@code null} for an entry the system posted itself (core plan 33). */
        @Nullable UUID createdBy,
        List<JournalLineView> lines) {
}
