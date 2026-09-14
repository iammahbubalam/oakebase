package com.oakebase.accounting.internal.persistence;

import com.oakebase.accounting.internal.domain.JournalLine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/**
 * Module-private. {@code JournalLine} is normally reached only as a child of {@code JournalEntry}
 * (append-only, never queried standalone) — this repository exists for exactly one cheap
 * existence check: whether an account has ever been posted to, before archiving it.
 */
public interface JournalLineRepository extends JpaRepository<JournalLine, UUID> {

    boolean existsByAccountId(UUID accountId);
}
