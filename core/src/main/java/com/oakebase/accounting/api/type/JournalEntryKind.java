package com.oakebase.accounting.api.type;

/**
 * What kind of entry a journal entry is (core plan 43, X0), so a report can show "before / after audit adjustments" or
 * leave closing entries out without matching on {@code source_doc_type} strings. Mirrors {@code journal_entry_kind_valid}
 * in {@code V10__accounting.sql}.
 *
 * <p>Today the aggregate derives {@link #NORMAL} or {@link #OPENING}; the others are set by the plans named on each value.
 */
public enum JournalEntryKind {

    /** An ordinary posting. */
    NORMAL,
    /** Loads a position the business already had when it adopted the system. */
    OPENING,
    /** A month-end accrual (core plan 43, X7). */
    ACCRUAL,
    /** The mirror an accrual posts on the first day of the next period (core plan 43, X7). */
    AUTO_REVERSAL,
    /** An adjustment the auditor asked for after the period closed (core plan 43, X7). */
    AUDIT_ADJUSTMENT,
    /** The entry that closes income and expense into retained earnings (core plan 41, F8). */
    YEAR_END_CLOSE;

    /** The kind the aggregate gives an entry of this source type. */
    public static JournalEntryKind of(String sourceDocType) {
        return SourceDocType.isHistorical(sourceDocType) ? OPENING : NORMAL;
    }
}
