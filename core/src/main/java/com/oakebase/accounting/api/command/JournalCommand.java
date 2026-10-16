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
 * @param locationId    the place the business happened (a shop, a depot), or {@code null} for a posting that
 *                      belongs to no place (a head-office adjustment). Stamped onto <em>every line</em>, not the
 *                      entry: profit by shop is a sum over lines (core plan 25, rule 19).
 * @param orgUnitId     the org unit that answered for it. {@code null} means "whoever answers for
 *                      {@code locationId} now" - a caller that has the source document's own stamp (a
 *                      sales invoice, a delivery) passes it, so a posting made after a reorganization still
 *                      follows the document, not today's tree
 * @param sourceDocType what caused the entry — {@code "GRN"}, {@code "SUPPLIER_INVOICE"},
 *                      {@code "SALES_INVOICE"}, {@code "PAYMENT"} from those modules;
 *                      {@code "MANUAL"} or {@code "OPENING_BALANCE"} from the manual endpoint
 * @param sourceDocId   the document this entry records, or {@code null} for a manual entry
 */
public record JournalCommand(
        UUID organizationId,
        UUID locationId,
        UUID orgUnitId,
        Instant occurredAt,
        String sourceDocType,
        UUID sourceDocId,
        String memo,
        List<JournalLineCommand> lines) {
}
