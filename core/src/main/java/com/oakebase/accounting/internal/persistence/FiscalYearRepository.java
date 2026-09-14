package com.oakebase.accounting.internal.persistence;

import com.oakebase.accounting.internal.domain.FiscalYear;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Module-private. */
public interface FiscalYearRepository extends JpaRepository<FiscalYear, UUID> {

    /**
     * Fetch-joins {@code periods} — {@code listYears} maps every year to its twelve periods, and
     * a plain derived query would cost one extra select per year (measured: 1 year → 2 statements,
     * 4 years → 5). {@code distinct} because the join multiplies year rows by their period count;
     * the entity's own {@code @OrderBy("periodNo ASC")} keeps each year's periods in order.
     */
    @Query("""
            select distinct y from FiscalYear y
            left join fetch y.periods
            where y.organizationId = :organizationId
            order by y.startsOn asc
            """)
    List<FiscalYear> findByOrganizationIdOrderByStartsOnAsc(UUID organizationId);

    /** True if any existing year for the org shares a day with {@code [startsOn, endsOn]}. */
    @Query("""
            select count(y) > 0 from FiscalYear y
            where y.organizationId = :organizationId
              and y.startsOn <= :endsOn
              and y.endsOn >= :startsOn
            """)
    boolean existsOverlapping(UUID organizationId, LocalDate startsOn, LocalDate endsOn);
}
