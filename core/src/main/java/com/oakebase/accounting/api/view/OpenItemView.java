package com.oakebase.accounting.api.view;

import com.oakebase.accounting.api.type.OpenItemSide;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One thing a party owes or has paid that is not yet fully matched (core plan 43, X3b): a line of a posted document on the
 * receivable or payable control account.
 *
 * @param entryId       the journal entry
 * @param entryNo       its number
 * @param sourceDocType the document that produced it, as its module names it
 * @param sourceDocId   that document
 * @param occurredAt    when it happened in the business
 * @param dueOn         when it falls due, if the document said; null until it does
 * @param side          a bill, or money
 * @param amount        what the line carries
 * @param open          what is left after the matches in force; more than zero
 */
public record OpenItemView(UUID entryId, String entryNo, String sourceDocType, UUID sourceDocId, Instant occurredAt,
                           LocalDate dueOn, OpenItemSide side, BigDecimal amount, BigDecimal open) {
}
