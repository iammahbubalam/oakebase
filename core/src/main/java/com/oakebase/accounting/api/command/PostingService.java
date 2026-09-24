package com.oakebase.accounting.api.command;

import com.oakebase.accounting.api.view.JournalEntryView;

import java.time.Instant;
import java.util.UUID;

/**
 * The one way anything writes to the general ledger. {@code purchasing} and {@code sales} call
 * {@link #post} with the debits and credits their document implies; the manual-entry endpoint
 * calls it with an accountant's adjusting entry. There is no update and no delete — a mistake is
 * corrected with {@link #reverse}, which posts the mirror entry and leaves the original untouched
 * (rule 3, spec §9.3).
 *
 * <p>Not authorization-checked: this is a module-to-module contract and the caller has already
 * authorized the action (spec §12.2). The HTTP entry point checks {@code ACCOUNTING.POST} and
 * owns {@code Idempotency-Key} before it gets here.
 */
public interface PostingService {

    /**
     * Validates and posts a balanced entry: Σ debits = Σ credits, at least two lines, every line
     * against a postable account in {@code command.organizationId()}, and {@code occurredAt}
     * inside an open fiscal period. Allocates a gapless {@code entry_no} and writes the entry and
     * its lines in the calling transaction.
     */
    JournalEntryView post(JournalCommand command);

    /**
     * Posts the reversing mirror of an existing entry — every line's debit and credit swapped,
     * {@code sourceDocType = "REVERSAL"}, {@code reversalOfId} pointing at the original. Refused if
     * the original is itself a reversal, or has already been reversed. The reversal's own
     * {@code occurredAt} must land in an open period.
     */
    JournalEntryView reverse(UUID entryId, Instant occurredAt);

    /**
     * Refuses {@code occurredAt} exactly as {@link #post} would — no fiscal period covering it, or
     * a closed one — without posting anything, and takes the same period lock {@code post} does.
     * For a document that is dated in the books but has no value to post (a zero-cost delivery,
     * a free invoice): skipping {@code post} must not also skip the calendar.
     *
     * @throws com.oakebase.platform.api.error.DomainException
     *         {@code ACCOUNTING.NO_PERIOD_FOR_DATE} or {@code ACCOUNTING.PERIOD_CLOSED}
     */
    void requireOpenPeriod(UUID organizationId, Instant occurredAt);
}
