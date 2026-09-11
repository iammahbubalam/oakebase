package com.oakebase.accounting.internal.persistence;

import com.oakebase.accounting.internal.domain.FiscalYear;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Module-private. */
public interface FiscalYearRepository extends JpaRepository<FiscalYear, UUID> {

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
