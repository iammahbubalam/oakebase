package com.oakebase.purchasing.api.type;

/**
 * Which kind of document a {@code SupplierPayment} settles (plan 13). Each constant's {@link #name()}
 * is exactly the {@code sourceDocType} that document posts under (see {@code JournalCommand}), so a
 * caller-supplied value here is passed straight to {@code LedgerQuery.entriesForDocument} with no
 * translation table to keep in sync.
 */
public enum PaidDocumentType {
    SUPPLIER_INVOICE,
    DIRECT_PURCHASE
}
