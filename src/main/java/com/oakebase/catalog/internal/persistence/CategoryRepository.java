package com.oakebase.catalog.internal.persistence;

import com.oakebase.catalog.internal.domain.Category;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/** Module-private. */
public interface CategoryRepository extends JpaRepository<Category, UUID> {

    boolean existsByOrganizationIdAndCode(UUID organizationId, Code code);

    List<Category> findByOrganizationIdOrderByCodeAsc(UUID organizationId);

    /** {@code Product} validates a category reference against this — same organization, active. */
    boolean existsByIdAndOrganizationIdAndStatus(UUID id, UUID organizationId, LifecycleStatus status);
}
