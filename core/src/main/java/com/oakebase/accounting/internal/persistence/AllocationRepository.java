package com.oakebase.accounting.internal.persistence;

import com.oakebase.accounting.internal.domain.Allocation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/** Module-private. Reads of what is open and what is settled are SQL over {@code live_allocation} (see {@code OpenItemReader}). */
public interface AllocationRepository extends JpaRepository<Allocation, UUID> {

    /** A match of this organization, found by id - another organization's is the same as none (rule 16). */
    Optional<Allocation> findByIdAndOrganizationId(UUID id, UUID organizationId);

    /** Whether the match has been undone. */
    boolean existsByUnapplyOfId(UUID unapplyOfId);
}
