package com.oakebase.catalog.internal.persistence;

import com.oakebase.catalog.api.view.ProductSummary;
import com.oakebase.catalog.internal.domain.Product;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface ProductRepository extends JpaRepository<Product, UUID> {

    boolean existsByOrganizationIdAndCode(UUID organizationId, Code code);

    boolean existsByOrganizationIdAndBarcode(UUID organizationId, String barcode);

    List<Product> findByParentProductIdOrderByCodeAsc(UUID parentProductId);

    boolean existsByIdAndStatus(UUID id, LifecycleStatus status);

    /** A parent reference must resolve here — same organization, existence and scope in one check. */
    boolean existsByIdAndOrganizationId(UUID id, UUID organizationId);

    /** Whether any product already points at {@code id} as its parent — the reverse one-level-deep check. */
    boolean existsByParentProductId(UUID parentProductId);

    /**
     * Whether {@code id} already has a parent of its own — the one-level-deep check. A projection
     * rather than loading the row: {@code ProductService} asks this on every create/update that
     * names a parent, and the caller has no business holding a full aggregate for it.
     */
    @Query("select p.parentProductId from Product p where p.id = :id")
    Optional<UUID> findParentProductIdById(UUID id);

    @Query("select p.organizationId from Product p where p.id = :id")
    Optional<UUID> findOrganizationIdById(UUID id);

    @Query("select p.baseUomId from Product p where p.id = :id")
    Optional<UUID> findBaseUomIdById(UUID id);

    @Query("select p.batchTracked from Product p where p.id = :id")
    Optional<Boolean> findBatchTrackedById(UUID id);

    @Query("select p.shelfLifeDays from Product p where p.id = :id")
    Optional<Integer> findShelfLifeDaysById(UUID id);

    /** First page of the organization's list, keyset-ordered by (code, id) — core plan 18. */
    @Query("select p from Product p where p.organizationId = :organizationId order by p.code asc, p.id asc")
    List<Product> firstPage(UUID organizationId, Limit limit);

    /** The page after the row carrying ({@code code}, {@code id}). */
    @Query("""
            select p from Product p where p.organizationId = :organizationId
              and (p.code > :code or (p.code = :code and p.id > :id))
            order by p.code asc, p.id asc""")
    List<Product> pageAfter(UUID organizationId, Code code, UUID id, Limit limit);

    /** Backs {@code baseUomsOf} - one {@code IN} query, the primary key serves it (core plan 30). */
    @Query("select e.id as productId, e.baseUomId as baseUomId from Product e where e.id in :ids")
    List<BaseUomRow> baseUomsByIdIn(Collection<UUID> ids);

    /** Backs {@code categoriesOf} - one {@code IN} query, the primary key serves it (core plan 43, X1c). */
    @Query("select e.id as productId, e.categoryId as categoryId from Product e where e.id in :ids and e.categoryId is not null")
    List<CategoryRow> categoriesByIdIn(Collection<UUID> ids);

    /** Backs {@code batchTrackedOf} - one {@code IN} query (core plan 30). */
    @Query("select e.id from Product e where e.id in :ids and e.batchTracked = true")
    List<UUID> batchTrackedIdsIn(Collection<UUID> ids);

    interface CategoryRow {
        UUID getProductId();

        UUID getCategoryId();
    }

    interface BaseUomRow {
        UUID getProductId();

        UUID getBaseUomId();
    }

    /** Backs {@code summariesOf} — one {@code IN} query, the primary key serves it. */
    @Query("select new com.oakebase.catalog.api.view.ProductSummary(e.id, e.code, e.name) from Product e where e.id in :ids")
    List<ProductSummary> summariesByIdIn(Collection<UUID> ids);

    /**
     * One page of the {@code ?q=} search (core plan 19c): code starts with {@code prefix} or name
     * contains {@code contains} (both already lower-cased and escaped by {@code SearchText}),
     * keyset-ordered by (code, id) like the unfiltered list. Native SQL on purpose: {@code lower(code)}
     * and {@code lower(name)} must be written exactly as the {@code V16} indexes are, which JPQL over
     * the converted {@code Code} attribute cannot do. {@code afterCode} null = first page.
     */
    @Query(nativeQuery = true, value = """
            SELECT * FROM catalog.product
            WHERE organization_id = :organizationId
              AND (lower(code) LIKE :prefix ESCAPE '\\' OR lower(name) LIKE :contains ESCAPE '\\')
              AND (CAST(:afterCode AS varchar) IS NULL OR (code, id) > (CAST(:afterCode AS varchar), CAST(:afterId AS uuid)))
            ORDER BY code, id
            LIMIT :limit""")
    List<Product> search(UUID organizationId, String prefix, String contains, String afterCode, UUID afterId,
                         int limit);
}
