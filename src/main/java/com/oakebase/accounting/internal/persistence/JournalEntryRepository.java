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

    List<JournalEntry> findBySourceDocTypeAndSourceDocIdOrderByOccurredAtAsc(
            String sourceDocType, UUID sourceDocId);

    /** The owning organization, without loading the entry — for the scope check on read/reverse. */
    @Query("select e.organizationId from JournalEntry e where e.id = :id")
    Optional<UUID> findOrganizationIdById(UUID id);
}
