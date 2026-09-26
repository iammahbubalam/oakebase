package com.oakebase.accounting.internal.domain;

import com.oakebase.accounting.api.type.FiscalStatus;
import com.oakebase.platform.api.jpa.AuditableEntity;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A fiscal year and the twelve contiguous {@link FiscalPeriod}s it owns. The periods are generated
 * once, on creation, from a start date — period 1 begins on {@code startsOn}, each subsequent
 * period on the first of the next month, period 12 ending on {@code startsOn + 1 year - 1 day}.
 * July–June is the Bangladesh default (spec §9.4); the start month is configurable per organization
 * and the caller passes the resolved date in.
 *
 * <p>The aggregate root — the periods have no lifecycle independent of the year. Closing and
 * reopening a single period is done through {@link FiscalPeriod} directly (it carries its own
 * {@code @Version}); the year is the consistency boundary only for creation.
 *
 * <p>Years do not overlap within an organization — a cross-aggregate check that lives in
 * {@code FiscalCalendarService}, not here.
 */
@Entity
@Table(name = "fiscal_year", schema = "accounting")
public class FiscalYear extends AuditableEntity {

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "label", nullable = false, length = 20, updatable = false)
    private String label;

    @Column(name = "starts_on", nullable = false, updatable = false)
    private LocalDate startsOn;

    @Column(name = "ends_on", nullable = false, updatable = false)
    private LocalDate endsOn;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private FiscalStatus status;

    @OneToMany(mappedBy = "fiscalYear", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    @OrderBy("periodNo ASC")
    private List<FiscalPeriod> periods = new ArrayList<>();

    protected FiscalYear() {
    }

    private FiscalYear(UUID organizationId, LocalDate startsOn) {
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.startsOn = Objects.requireNonNull(startsOn, "startsOn");
        this.endsOn = startsOn.plusYears(1).minusDays(1);
        this.label = startsOn.getYear() == endsOn.getYear()
                ? String.valueOf(startsOn.getYear())
                : startsOn.getYear() + "-" + endsOn.getYear();
        this.status = FiscalStatus.OPEN;
        for (int n = 1; n <= 12; n++) {
            LocalDate periodStart = startsOn.plusMonths(n - 1);
            LocalDate periodEnd = n == 12 ? endsOn : startsOn.plusMonths(n).minusDays(1);
            periods.add(new FiscalPeriod(this, n, periodStart, periodEnd));
        }
    }

    /** Builds the year and its twelve periods in memory; the caller persists it (cascade). */
    public static FiscalYear open(UUID organizationId, LocalDate startsOn) {
        return new FiscalYear(organizationId, startsOn);
    }

    /**
     * The first day of the fiscal year that contains {@code today}, for a year starting on the 1st
     * of {@code startMonth}. July start: 2026-09-26 → 2026-07-01; 2026-03-10 → 2025-07-01.
     */
    public static LocalDate startContaining(LocalDate today, int startMonth) {
        int year = today.getMonthValue() >= startMonth ? today.getYear() : today.getYear() - 1;
        return LocalDate.of(year, startMonth, 1);
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public String getLabel() {
        return label;
    }

    public LocalDate getStartsOn() {
        return startsOn;
    }

    public LocalDate getEndsOn() {
        return endsOn;
    }

    public FiscalStatus getStatus() {
        return status;
    }

    public List<FiscalPeriod> getPeriods() {
        return List.copyOf(periods);
    }
}
