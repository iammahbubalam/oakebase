package com.oakebase.supplier.internal.persistence;

import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import com.oakebase.supplier.api.view.SupplierSummary;
import com.oakebase.supplier.internal.domain.Supplier;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface SupplierRepository extends JpaRepository<Supplier, UUID> {

    boolean existsByOrganizationIdAndCode(UUID organizationId, Code code);

    boolean existsByOrganizationIdAndBin(UUID organizationId, String bin);

    boolean existsByIdAndStatus(UUID id, LifecycleStatus status);

    @Query("select s.organizationId from Supplier s where s.id = :id")
    Optional<UUID> findOrganizationIdById(UUID id);

    /** Keyset page by (code, id) — core plan 18. {@code afterCode} null = first page. */
    @Query("""
            select s from Supplier s where s.organizationId = :organizationId
              and (:afterCode is null or s.code > :afterCode or (s.code = :afterCode and s.id > :afterId))
            order by s.code asc, s.id asc""")
    List<Supplier> page(UUID organizationId, Code afterCode, UUID afterId, Limit limit);

    /** Backs {@code summariesOf} — one {@code IN} query, the primary key serves it. */
    @Query("select new com.oakebase.supplier.api.view.SupplierSummary(e.id, e.code, e.name) from Supplier e where e.id in :ids")
    List<SupplierSummary> summariesByIdIn(Collection<UUID> ids);

    /**
     * One page of the {@code ?q=} search (core plan 19c): code starts with {@code prefix} or name
     * contains {@code contains} (both already lower-cased and escaped by {@code SearchText}),
     * keyset-ordered by (code, id) like the unfiltered list. Native SQL on purpose: {@code lower(code)}
     * and {@code lower(name)} must be written exactly as the {@code V16} indexes are, which JPQL over
     * the converted {@code Code} attribute cannot do. {@code afterCode} null = first page.
     */
    @Query(nativeQuery = true, value = """
            SELECT * FROM supplier.supplier
            WHERE organization_id = :organizationId
              AND (lower(code) LIKE :prefix ESCAPE '\\' OR lower(name) LIKE :contains ESCAPE '\\')
              AND (CAST(:afterCode AS varchar) IS NULL OR (code, id) > (CAST(:afterCode AS varchar), CAST(:afterId AS uuid)))
            ORDER BY code, id
            LIMIT :limit""")
    List<Supplier> search(UUID organizationId, String prefix, String contains, String afterCode, UUID afterId,
                          int limit);
}
