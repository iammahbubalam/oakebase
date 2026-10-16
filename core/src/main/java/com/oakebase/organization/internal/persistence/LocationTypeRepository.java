package com.oakebase.organization.internal.persistence;

import com.oakebase.organization.internal.domain.LocationType;
import com.oakebase.shared.Code;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. A type is visible to a company if it is a system type or the company's own. */
public interface LocationTypeRepository extends JpaRepository<LocationType, UUID> {

    boolean existsByOrganizationIdIsNullAndCode(Code code);

    boolean existsByOrganizationIdAndCode(UUID organizationId, Code code);

    /** Explicit fetch join, never an eager collection (guide §6.2). */
    @Query("select distinct t from LocationType t left join fetch t.capabilities where t.id = :id")
    Optional<LocationType> findWithCapabilities(@Param("id") UUID id);

    @Query("""
            select distinct t from LocationType t left join fetch t.capabilities
            where t.organizationId is null or t.organizationId = :organizationId
            """)
    List<LocationType> findVisibleTo(@Param("organizationId") UUID organizationId);

    /** The business word for each type id, for labelling locations in one query. */
    @Query("select t.id as id, t.code as code from LocationType t where t.id in :ids")
    List<CodeRow> codesByIdIn(@Param("ids") Collection<UUID> ids);

    interface CodeRow {
        UUID getId();

        Code getCode();
    }
}
