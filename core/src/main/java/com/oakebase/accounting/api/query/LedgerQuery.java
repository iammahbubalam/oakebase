package com.oakebase.accounting.api.query;

import com.oakebase.accounting.api.view.AllocationView;
import com.oakebase.accounting.api.view.InstalmentView;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.accounting.api.view.PaidDocumentView;
import com.oakebase.accounting.api.view.SettledDocumentView;
import com.oakebase.accounting.api.view.TrialBalanceRow;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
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

    /** Every payment allocated against this invoice entry, oldest first — plan 13's traceability
     *  surface. Empty means nothing has been paid toward it yet. */
    List<AllocationView> allocationsFor(UUID invoiceJournalEntryId);

    /** The one invoice/purchase entry a payment's own journal entry settled, if any — the reverse
     *  of {@link #entriesForDocument}, for a payment's own read to show what it paid without the
     *  caller walking {@code allocation} directly. Empty only if this entry is not itself a
     *  payment — every {@code SupplierPayment} writes its allocation in the same transaction as its
     *  posting (rule 6), so a real payment with no allocation row is a data-integrity bug, not a
     *  legitimate case a caller should expect to handle. */
    Optional<JournalEntryView> entryForPayment(UUID paymentJournalEntryId);

    /**
     * For each document, the sum of payment allocations against its journal entries — what has been
     * paid on it so far (core plan 18e). One query for the whole collection, so a page of invoices
     * costs one ledger read, not two per row; {@link #allocationsFor} is the per-entry form. A
     * document with nothing paid is absent from the map; an empty collection runs no query.
     */
    Map<UUID, BigDecimal> amountsPaid(String sourceDocType, Collection<UUID> sourceDocIds);

    /**
     * For each payment document ({@code RECEIPT}, {@code PAYMENT}), the document its allocation
     * settled — the batch form of {@link #entryForPayment} (core plan 18e). A payment with no
     * allocation is absent; an empty collection runs no query.
     */
    Map<UUID, PaidDocumentView> paidDocuments(String paymentSourceDocType, Collection<UUID> paymentDocIds);

    /**
     * For each payment document ({@code RECEIPT}, {@code PAYMENT}), every match in force on it - which documents it settled and
     * for how much, oldest first (core plan 43, X3c). The form for payments that settle several bills, or none: a payment with
     * nothing matched (an advance, or every match undone) is absent. One query for the whole collection; an empty collection
     * runs none.
     */
    Map<UUID, List<SettledDocumentView>> settlements(String paymentSourceDocType, Collection<UUID> paymentDocIds);

    /**
     * For each document, the days its receivable or payable fell due and how much of its total falls on each (core plan 43,
     * X3e) - read from the due dates on the document's ledger lines, oldest first, same-day lines added up. A document whose
     * lines carry no due date is absent. One query for the whole collection; an empty collection runs none.
     */
    Map<UUID, List<InstalmentView>> instalments(String sourceDocType, Collection<UUID> sourceDocIds);
}
