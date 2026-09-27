package com.oakebase.catalog.internal.persistence;

import com.oakebase.catalog.api.view.UomSummary;
import com.oakebase.catalog.internal.domain.Uom;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Module-private. */
public interface UomRepository extends JpaRepository<Uom, UUID> {

    boolean existsByCode(Code code);

    List<Uom> findAllByOrderByCodeAsc();

    boolean existsByIdAndStatus(UUID id, LifecycleStatus status);

    /** First page of the global list, keyset-ordered by (code, id) — core plan 18. */
    @Query("select u from Uom u order by u.code asc, u.id asc")
    List<Uom> firstPage(Limit limit);

    /** The page after the row carrying ({@code code}, {@code id}). */
    @Query("select u from Uom u where u.code > :code or (u.code = :code and u.id > :id) order by u.code asc, u.id asc")
    List<Uom> pageAfter(Code code, UUID id, Limit limit);

    /** Backs {@code summariesOf} — one {@code IN} query, the primary key serves it. */
    @Query("select new com.oakebase.catalog.api.view.UomSummary(e.id, e.code, e.name) from Uom e where e.id in :ids")
    List<UomSummary> summariesByIdIn(Collection<UUID> ids);
}
