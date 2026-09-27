package com.oakebase.organization.internal.persistence;

import com.oakebase.organization.api.view.BranchSummary;
import com.oakebase.organization.internal.domain.Branch;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. Other modules reach branches through {@code organization.api.BranchQuery}. */
public interface BranchRepository extends JpaRepository<Branch, UUID> {

    Optional<Branch> findByOrganizationIdAndCode(UUID organizationId, Code code);

    boolean existsByOrganizationIdAndCode(UUID organizationId, Code code);

    List<Branch> findByOrganizationIdOrderByCodeAsc(UUID organizationId);

    /**
     * The owning organization, without loading the branch. Read on the authorization path when a
     * grant at organization level has to be matched against a branch-scoped target, so it stays a
     * single indexed column read rather than hydrating an aggregate and its embedded address.
     */
    @Query("select b.organizationId from Branch b where b.id = :id")
    Optional<UUID> findOrganizationIdById(UUID id);

    /** Guards archiving an organization that still has live branches. */
    boolean existsByOrganizationIdAndStatus(UUID organizationId, LifecycleStatus status);

    /** Existence check without loading the aggregate. See OrganizationRepository. */
    boolean existsByIdAndStatus(UUID id, LifecycleStatus status);

    /** Backs {@code summariesOf} — one {@code IN} query, the primary key serves it. */
    @Query("select new com.oakebase.organization.api.view.BranchSummary(e.id, e.code, e.name) from Branch e where e.id in :ids")
    List<BranchSummary> summariesByIdIn(Collection<UUID> ids);
}
