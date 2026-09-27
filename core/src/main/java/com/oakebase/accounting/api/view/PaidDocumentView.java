package com.oakebase.accounting.api.view;

import java.util.UUID;

/**
 * The document a payment settled, as the ledger recorded it: the {@code source_doc_type} and
 * {@code source_doc_id} of the invoice-side journal entry its allocation points at.
 */
public record PaidDocumentView(String sourceDocType, UUID sourceDocId) {
}
