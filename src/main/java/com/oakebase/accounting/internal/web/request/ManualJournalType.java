package com.oakebase.accounting.internal.web.request;

/**
 * The {@code source_doc_type} values a client may set on a manual journal entry. A document type
 * like {@code SALES_INVOICE} is set only by the module that owns that document, never by an HTTP
 * caller.
 */
public enum ManualJournalType {
    /** An accountant's adjusting entry. */
    MANUAL,
    /** The one entry that loads a business's existing position when it adopts the system. */
    OPENING_BALANCE
}
