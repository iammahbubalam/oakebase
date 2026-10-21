package com.oakebase.accounting.api.type;

/**
 * Who may post to an account by hand (core plan 43, X0). Mirrors {@code account_posting_restriction_valid} in
 * {@code V10__accounting.sql}; the two move together.
 *
 * <p>It is not a setting an account manager chooses: a database trigger sets {@link #SYSTEM_ONLY} on every control
 * account (see {@link AccountRole#isControl()}) and never loosens it. The trigger guarantees the flag; the refusals are
 * made by the manual journal path and the posting engine.
 */
public enum PostingRestriction {

    /** An ordinary account: a manual journal entry may post to it. */
    ANY,

    /**
     * A control account: only the flow that owns it posts to it - invoices and receipts for receivables, stock
     * movements for inventory - so the sub-ledger and the stock ledger stay whole. The one exception is a receivable
     * or payable adjustment by a holder of {@code ACCOUNTING.CONTROL_ADJUST} that names the party.
     */
    SYSTEM_ONLY
}
