package com.oakebase.catalog.internal.persistence;

import com.oakebase.catalog.internal.domain.TaxCode;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

/** Module-private. */
public interface TaxCodeRepository extends JpaRepository<TaxCode, UUID> {

    boolean existsByCode(Code code);

    List<TaxCode> findAllByOrderByCodeAsc();

    boolean existsByIdAndStatus(UUID id, LifecycleStatus status);

    /** First page of the global list, keyset-ordered by (code, id) — core plan 18. */
    @Query("select t from TaxCode t order by t.code asc, t.id asc")
    List<TaxCode> firstPage(Limit limit);

    /** The page after the row carrying ({@code code}, {@code id}). */
    @Query("select t from TaxCode t where t.code > :code or (t.code = :code and t.id > :id) order by t.code asc, t.id asc")
    List<TaxCode> pageAfter(Code code, UUID id, Limit limit);
}
