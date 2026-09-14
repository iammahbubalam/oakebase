package com.oakebase.accounting.internal.persistence;

import com.oakebase.accounting.internal.domain.JournalEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface JournalEntryRepository extends JpaRepository<JournalEntry, UUID> {

    /** The {@code journal_entry_reversal_once_idx} unique index is the database twin of this check. */
    boolean existsByReversalOfId(UUID reversalOfId);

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
}
