package com.oakebase.accounting.api.query;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.view.AllocationView;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.accounting.api.view.TrialBalanceRow;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Read access to the general ledger, for other modules and the reporting endpoints. No write path,
 * and no authorization check — a module-to-module contract; the caller has already authorized
 * (spec §12.2). The HTTP layer checks {@code ACCOUNTING.READ} and scope before it calls here.
 */
public interface LedgerQuery {

    /**
     * One row per account that has at least one line, within {@code fiscalYearId} and up to
     * {@code asOf} (inclusive; {@code null} means no upper bound). The sum of every row's
     * {@code net} is exactly zero for a valid ledger — that is test 3.
     */
    List<TrialBalanceRow> trialBalance(UUID organizationId, UUID fiscalYearId, Instant asOf);

    /**
     * Σ(debit − credit) on every line against this account up to {@code asOf} (inclusive;
     * {@code null} means all). Positive is a net debit balance, negative a net credit — the caller
     * reads it against the account's {@code normalBalance} for a "natural" figure.
     */
    BigDecimal accountBalance(UUID accountId, Instant asOf);

    /** Every entry a given source document produced, oldest first — document→ledger traceability. */
    List<JournalEntryView> entriesForDocument(String sourceDocType, UUID sourceDocId);

    /**
     * The account carrying a well-known {@link AccountRole} for an organization — how a document
     * resolves where to post without hard-coding a code. Empty if the organization has not mapped
     * that role.
     */
    Optional<UUID> accountFor(UUID organizationId, AccountRole role);

    /** Every payment allocated against this invoice entry, oldest first — plan 13's traceability
     *  surface. Empty means nothing has been paid toward it yet. */
    List<AllocationView> allocationsFor(UUID invoiceJournalEntryId);

    /** The one invoice/purchase entry a payment's own journal entry settled, if any — the reverse
     *  of {@link #entriesForDocument}, for a payment's own read to show what it paid without the
     *  caller walking {@code payment_allocation} directly. Empty only if this entry is not itself a
     *  payment — every {@code SupplierPayment} writes its allocation in the same transaction as its
     *  posting (rule 6), so a real payment with no allocation row is a data-integrity bug, not a
     *  legitimate case a caller should expect to handle. */
    Optional<JournalEntryView> entryForPayment(UUID paymentJournalEntryId);
}
