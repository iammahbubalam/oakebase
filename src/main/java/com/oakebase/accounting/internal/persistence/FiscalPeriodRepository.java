package com.oakebase.accounting.internal.persistence;

import com.oakebase.accounting.internal.domain.FiscalPeriod;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface FiscalPeriodRepository extends JpaRepository<FiscalPeriod, UUID> {

    /** The owning organization, without loading the period's year — for the scope check on close. */
    @Query("select p.fiscalYear.organizationId from FiscalPeriod p where p.id = :id")
    Optional<UUID> findOrganizationIdById(UUID id);

    /**
     * The fiscal period covering {@code date} for {@code organizationId}, row-locked
     * {@code FOR UPDATE} — a posting reads it locked before checking {@code isOpen()}, so a period
     * close that commits first makes the post see {@code CLOSED} rather than racing it (plan 10
     * concurrency note).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select p from FiscalPeriod p
            where p.fiscalYear.organizationId = :organizationId
              and p.startsOn <= :date and p.endsOn >= :date
            """)
    Optional<FiscalPeriod> lockForOrganizationAndDate(UUID organizationId, LocalDate date);
}
