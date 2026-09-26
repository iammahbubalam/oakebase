package com.oakebase.catalog.internal.persistence;

import com.oakebase.catalog.internal.domain.Category;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

/** Module-private. */
public interface CategoryRepository extends JpaRepository<Category, UUID> {

    boolean existsByOrganizationIdAndCode(UUID organizationId, Code code);

    /** {@code Product} validates a category reference against this — same organization, active. */
    boolean existsByIdAndOrganizationIdAndStatus(UUID id, UUID organizationId, LifecycleStatus status);

    /** First page of the organization's list, keyset-ordered by (code, id) — core plan 18. */
    @Query("select c from Category c where c.organizationId = :organizationId order by c.code asc, c.id asc")
    List<Category> firstPage(UUID organizationId, Limit limit);

    /** The page after the row carrying ({@code code}, {@code id}). */
    @Query("""
            select c from Category c where c.organizationId = :organizationId
              and (c.code > :code or (c.code = :code and c.id > :id))
            order by c.code asc, c.id asc""")
    List<Category> pageAfter(UUID organizationId, Code code, UUID id, Limit limit);
}
