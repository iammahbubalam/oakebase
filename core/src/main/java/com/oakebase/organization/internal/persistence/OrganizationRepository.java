package com.oakebase.organization.internal.persistence;

import com.oakebase.organization.internal.domain.Organization;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface OrganizationRepository extends JpaRepository<Organization, UUID> {

    Optional<Organization> findByCode(Code code);

    boolean existsByCode(Code code);

    /**
     * Answers "does this exist and is it usable" without loading the aggregate. One indexed
     * count instead of hydrating an entity, all of its columns and its embedded address to read
     * a single boolean — and it keeps the caller free of method references over an Optional,
     * which some null analyses cannot prove safe.
     */
    boolean existsByIdAndStatus(UUID id, LifecycleStatus status);

    @Query("select o.id from Organization o where o.status = :status order by o.id")
    List<UUID> findIdsByStatus(LifecycleStatus status);
}
