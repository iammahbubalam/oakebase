package com.oakebase.sales.api.type;

/**
 * Which kind of document a {@code CustomerReceipt} settles (plan 14). This constant's {@link #name()}
 * is exactly the {@code sourceDocType} that document posts under (see {@code JournalCommand}), so a
 * caller-supplied value here is passed straight to {@code LedgerQuery.entriesForDocument} with no
 * translation table to keep in sync. Only one value so far — {@code sales} has no equivalent of
 * {@code purchasing}'s {@code DIRECT_PURCHASE}; a second constant is added if that ever changes.
 */
public enum PaidDocumentType {
    SALES_INVOICE
}
