package com.oakebase.accounting.api.query;

import com.oakebase.accounting.api.type.PartyType;
import com.oakebase.accounting.api.view.AgingView;
import com.oakebase.accounting.api.view.OpenItemView;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * What a party still owes or is owed, line by line, and how late it is (core plan 43, X3b) - read from the books, never stored
 * (rule 1). No write path, and no authorization check: a module-to-module contract like {@link LedgerQuery}; the caller has
 * authorized the party it asks about.
 *
 * <p><strong>As of a date</strong> is the business position at the end of that day in the organization's own time zone: a
 * document counts if it happened by then, and a match counts if the money's document and the bill's document both did. A match
 * that was later undone never counts - an undo is a correction, not an event. An entry that was reversed never shows, as it nets
 * to nothing. {@code null} means now, with nothing cut off.
 */
public interface OpenItemQuery {

    /**
     * The party's open items, bills and money both, oldest first; items with nothing left open are not listed. A party with
     * nothing in this organization's books - including one that belongs to another organization - gets an empty list.
     *
     * @throws com.oakebase.platform.api.error.DomainException if the organization does not exist
     */
    List<OpenItemView> itemsOf(UUID organizationId, PartyType partyType, UUID partyId, LocalDate asOf);

    /**
     * Every party of this kind with something open, sliced by days past due at the organization's own edges (its setting
     * {@code accounting.aging.bucket_days}, read now). Parties with nothing open are absent.
     */
    AgingView aging(UUID organizationId, PartyType partyType, LocalDate asOf);
}
