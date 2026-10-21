package com.oakebase.accounting.api.command;

import com.oakebase.accounting.api.view.AllocationView;

import java.util.List;
import java.util.UUID;

/**
 * Matches money to bills and takes a match back (core plan 43, X3b) - the open-item engine's published commands, by document.
 * {@link PaymentAllocationService} is the older one-payment-one-invoice form, by journal entry; both write the same matches.
 *
 * <p>Not authorization-checked: a module-to-module contract. The caller has already authorized its own documents
 * ({@code sales} the receipt and the invoices, {@code purchasing} the payment and the bills), as for
 * {@link PaymentAllocationService}. What this does check is the books' own rules, and organization boundaries: a document or a
 * match of another organization is simply not found.
 */
public interface SettlementService {

    /**
     * Settles the bills named in the command with the settlement document's money, all or nothing.
     *
     * <p>Locks the involved journal entries and lines in a fixed order, reads what is open, checks every application, and only
     * then writes - one match per pair of lines used (a one-line invoice paid by a one-line receipt is one match), applications
     * in the order given, each consuming the bill's lines in order and the settlement's lines in order. Explicit only: it
     * matches the amounts named and nothing else.
     *
     * @return the matches written, in application order
     * @throws com.oakebase.platform.api.error.DomainException
     *         {@code ACCOUNTING.ALLOCATION_DOCUMENT_NOT_FOUND} if a document has no entries in the organization;
     *         {@code ACCOUNTING.ALREADY_REVERSED} if any involved entry has been reversed;
     *         {@code ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE} if the amounts named for a bill are more than it has
     *         open; {@code ACCOUNTING.ALLOCATION_EXCEEDS_OPEN} if the total is more than the settlement has open - nothing is
     *         written in any of these cases
     */
    List<AllocationView> settle(SettlementCommand command, UUID settledBy);

    /**
     * Takes a match back, whole: records that it no longer holds, leaving the bill and the settlement open by that much again.
     * Nothing is edited or deleted - the undo is a row of its own, so the history keeps both. To take back only part of a
     * match, undo it and match again for less.
     *
     * <p>Audited ({@code ACCOUNTING.ALLOCATION_UNAPPLIED}). Does not post or reverse anything: the money stays where it was
     * recorded, only its matching changes.
     *
     * @return the match that was undone
     * @throws com.oakebase.platform.api.error.DomainException
     *         {@code ACCOUNTING.ALLOCATION_NOT_FOUND} if there is no such match in the organization (or the id names an
     *         undo); {@code ACCOUNTING.ALLOCATION_ALREADY_UNAPPLIED} if it was undone before
     */
    AllocationView unapply(UUID organizationId, UUID allocationId, UUID unappliedBy);
}
