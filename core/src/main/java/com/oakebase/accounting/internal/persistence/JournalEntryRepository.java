package com.oakebase.accounting.internal.persistence;

import com.oakebase.accounting.internal.domain.JournalEntry;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface JournalEntryRepository extends JpaRepository<JournalEntry, UUID> {

    /** The {@code journal_entry_reversal_once_idx} unique index is the database twin of this check. */
    boolean existsByReversalOfId(UUID reversalOfId);

    /**
     * {@code SELECT ... FOR UPDATE} on the entry a payment is about to settle — plan 13's
     * concurrency guard. A payment only ever targets one invoice/purchase, so there is only ever
     * one row to lock here, unlike {@code purchasing}'s own multi-row locking cases. Two concurrent
     * payments against the same entry serialize: the second blocks until the first commits, then
     * re-reads the now-lower remaining balance and correctly accepts or rejects against it.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from JournalEntry e where e.id = :id")
    Optional<JournalEntry> findForUpdate(UUID id);

    /**
     * Fetch-joins {@code lines} so {@code toView} does not trigger one extra select per entry —
     * {@code purchasing}/{@code sales} will call this for document→ledger traceability, and a
     * GRN+bill+payment chain against one document is already several entries. {@code distinct}
     * because the join multiplies entry rows by their line count; the entity's own
     * {@code @OrderBy("lineNo ASC")} keeps each entry's lines in order regardless.
     */
    @Query("""
            select distinct e from JournalEntry e
            left join fetch e.lines
            where e.sourceDocType = :sourceDocType and e.sourceDocId = :sourceDocId
            order by e.occurredAt asc
            """)
    List<JournalEntry> findBySourceDocTypeAndSourceDocIdOrderByOccurredAtAsc(
            String sourceDocType, UUID sourceDocId);

    /** The owning organization, without loading the entry — for the scope check on read/reverse. */
    @Query("select e.organizationId from JournalEntry e where e.id = :id")
    Optional<UUID> findOrganizationIdById(UUID id);

    /** {@code sourceDocType} is {@code NOT NULL}, so an empty result here is only ever "not found" —
     *  called only after existence is already confirmed by {@link #findOrganizationIdById}, so that
     *  ambiguity never matters in practice. Lets {@code ManualJournalService} tell a genuine manual
     *  entry ({@code "MANUAL"}/{@code "OPENING_BALANCE"}) apart from one owned by another module's
     *  document, without loading the whole entry. */
    @Query("select e.sourceDocType from JournalEntry e where e.id = :id")
    Optional<String> findSourceDocTypeById(UUID id);
}
