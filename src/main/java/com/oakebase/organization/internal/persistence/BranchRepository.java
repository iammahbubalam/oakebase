package com.oakebase.organization.internal.persistence;

import com.oakebase.organization.internal.domain.Branch;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. Other modules reach branches through {@code organization.api.BranchQuery}. */
public interface BranchRepository extends JpaRepository<Branch, UUID> {

    Optional<Branch> findByOrganizationIdAndCode(UUID organizationId, Code code);

    boolean existsByOrganizationIdAndCode(UUID organizationId, Code code);

    List<Branch> findByOrganizationIdOrderByCodeAsc(UUID organizationId);

    /** Guards archiving an organization that still has live branches. */
    boolean existsByOrganizationIdAndStatus(UUID organizationId, LifecycleStatus status);

    /** Existence check without loading the aggregate. See OrganizationRepository. */
    boolean existsByIdAndStatus(UUID id, LifecycleStatus status);
}
