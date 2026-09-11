package com.oakebase.accounting.api.command;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A balanced set of lines to post as one journal entry. The caller — {@code purchasing}/
 * {@code sales}, or the manual-entry endpoint — has already decided every debit and credit;
 * {@link PostingService#post} validates balance, that the accounts are postable and in the same
 * organization, and that {@code occurredAt} lands in an open fiscal period, then allocates the
 * {@code entry_no} and writes the entry and its lines in one transaction.
 *
 * @param sourceDocType what caused the entry — {@code "GRN"}, {@code "SUPPLIER_INVOICE"},
 *                      {@code "SALES_INVOICE"}, {@code "PAYMENT"} from those modules;
 *                      {@code "MANUAL"} or {@code "OPENING_BALANCE"} from the manual endpoint
 * @param sourceDocId   the document this entry records, or {@code null} for a manual entry
 */
public record JournalCommand(
        UUID organizationId,
        UUID branchId,
        Instant occurredAt,
        String sourceDocType,
        UUID sourceDocId,
        String memo,
        List<JournalLineCommand> lines) {
}
