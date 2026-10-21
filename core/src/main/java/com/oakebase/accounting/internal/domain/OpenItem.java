package com.oakebase.accounting.internal.domain;

import com.oakebase.accounting.api.type.PartyType;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * An open item (core plan 43, X3): a journal line on a receivable or payable control account that names a party - one
 * invoice, one bill, one receipt, one payment, one instalment. What it still has to be matched against is
 * {@link #open()}; that is never stored (rule 1) but read from the allocations in force.
 *
 * @param lineId    the journal line
 * @param entryId   the journal entry it sits in
 * @param accountId the control account
 * @param partyType whose it is
 * @param partyId   the customer or supplier
 * @param debit     true when the line is a debit item, false when it is a credit item
 * @param amount    what the line carries
 * @param open      what is left after the allocations in force; never negative, never more than {@code amount}
 */
public record OpenItem(UUID lineId, UUID entryId, UUID organizationId, UUID accountId, PartyType partyType, UUID partyId,
                       boolean debit, BigDecimal amount, BigDecimal open) {

    public OpenItem {
        if (open.signum() < 0 || open.compareTo(amount) > 0) {
            throw new IllegalArgumentException("open " + open + " must be between 0 and the line's " + amount);
        }
    }

    /** The same item once {@code matched} more of it has been matched - for planning several matches before any is written. */
    public OpenItem after(BigDecimal matched) {
        return new OpenItem(lineId, entryId, organizationId, accountId, partyType, partyId, debit, amount, open.subtract(matched));
    }
}
