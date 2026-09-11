package com.oakebase.platform.api.sequence;

import java.util.Objects;
import java.util.UUID;

/**
 * Identifies one counter in {@code platform.document_sequence}.
 *
 * <p>{@code scopeId} is stored in the table's {@code branch_id} column, but it is a <em>scope</em>
 * id, not strictly a branch: a document that has no branch (an org-level journal entry, say) keys
 * its counter on the organization id. The column keeps its name for now — renaming it is a
 * cosmetic follow-up.
 *
 * <p>{@code periodKey} is a plain string — a fiscal-year label like {@code "2026-2027"}, or
 * {@code "ALL"} for a series that never resets. {@code prefix} is prepended verbatim to the
 * formatted value ({@code "JE-2026-"} → {@code "JE-2026-000042"}).
 */
public record SequenceRef(UUID scopeId, String series, String periodKey, String prefix) {

    public SequenceRef {
        Objects.requireNonNull(scopeId, "scopeId");
        series = require(series, "series", 50);
        periodKey = periodKey == null || periodKey.isBlank() ? "ALL" : require(periodKey, "periodKey", 20);
        prefix = prefix == null ? "" : require(prefix, "prefix", 20);
    }

    /** A series that never resets, keyed only on the scope. */
    public static SequenceRef of(UUID scopeId, String series, String prefix) {
        return new SequenceRef(scopeId, series, "ALL", prefix);
    }

    private static String require(String value, String field, int max) {
        String trimmed = value == null ? "" : value.trim();
        if (field.equals("series") && trimmed.isEmpty()) {
            throw new IllegalArgumentException("series must not be blank");
        }
        if (trimmed.length() > max) {
            throw new IllegalArgumentException(field + " must be at most " + max + " characters");
        }
        return trimmed;
    }
}
