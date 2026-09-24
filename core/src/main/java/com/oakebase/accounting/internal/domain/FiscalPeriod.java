package com.oakebase.accounting.internal.domain;

import com.oakebase.accounting.api.type.FiscalStatus;
import com.oakebase.platform.api.error.DomainException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static com.oakebase.accounting.internal.error.AccountingError.PERIOD_ALREADY_CLOSED;
import static com.oakebase.accounting.internal.error.AccountingError.PERIOD_ALREADY_OPEN;
import static com.oakebase.accounting.internal.error.AccountingError.PERIOD_CLOSED;

/**
 * One month of a {@link FiscalYear}. Created only by the year (twelve at once, contiguous), never
 * on its own — hence no {@code create} factory here and a package-private constructor the year
 * calls.
 *
 * <p>No {@code AuditableEntity}: the table has no {@code created_*}/{@code updated_*} columns. Its
 * one mutation is {@link #close}/{@link #reopen}, which stamps {@code closed_at}/{@code closed_by}
 * specifically — an {@code updated_by} on top would say the same thing twice. Same shape as
 * {@code catalog.UomConversion}, but it keeps {@code @Version}: two accountants racing to close
 * the same period must not both win.
 */
@Entity
@Table(name = "fiscal_period", schema = "accounting")
public class FiscalPeriod {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fiscal_year_id", nullable = false, updatable = false)
    private FiscalYear fiscalYear;

    @Column(name = "period_no", nullable = false, updatable = false)
    private short periodNo;

    @Column(name = "starts_on", nullable = false, updatable = false)
    private LocalDate startsOn;

    @Column(name = "ends_on", nullable = false, updatable = false)
    private LocalDate endsOn;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private FiscalStatus status;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "closed_by")
    private UUID closedBy;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected FiscalPeriod() {
    }

    FiscalPeriod(FiscalYear fiscalYear, int periodNo, LocalDate startsOn, LocalDate endsOn) {
        this.fiscalYear = fiscalYear;
        this.periodNo = (short) periodNo;
        this.startsOn = startsOn;
        this.endsOn = endsOn;
        this.status = FiscalStatus.OPEN;
    }

    /**
     * @param by the actor closing the period, stamped for the audit trail
     */
    public void close(UUID by) {
        if (status == FiscalStatus.CLOSED) {
            throw DomainException.conflict(PERIOD_ALREADY_CLOSED,
                    "fiscal period " + periodNo + " is already closed");
        }
        this.status = FiscalStatus.CLOSED;
        this.closedAt = Instant.now();
        this.closedBy = by;
    }

    public void reopen() {
        if (status == FiscalStatus.OPEN) {
            throw DomainException.conflict(PERIOD_ALREADY_OPEN,
                    "fiscal period " + periodNo + " is already open");
        }
        this.status = FiscalStatus.OPEN;
        this.closedAt = null;
        this.closedBy = null;
    }

    public boolean isOpen() {
        return status == FiscalStatus.OPEN;
    }

    /** Refuses anything dated into this period once it is closed — the one statement of that rule,
     *  used by journal posting/reversal and by {@code PostingService.requireOpenPeriod}. */
    public void requireOpen() {
        if (!isOpen()) {
            throw new DomainException(PERIOD_CLOSED, "fiscal period " + periodNo + " is closed");
        }
    }

    /** Inclusive both ends — the period covers whole days. */
    public boolean contains(LocalDate date) {
        return !date.isBefore(startsOn) && !date.isAfter(endsOn);
    }

    public UUID getId() {
        return id;
    }

    public FiscalYear getFiscalYear() {
        return fiscalYear;
    }

    public short getPeriodNo() {
        return periodNo;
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

    public Instant getClosedAt() {
        return closedAt;
    }

    public UUID getClosedBy() {
        return closedBy;
    }

    public long getVersion() {
        return version;
    }

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof FiscalPeriod that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return FiscalPeriod.class.hashCode();
    }

    @Override
    public String toString() {
        return "FiscalPeriod[" + periodNo + " " + startsOn + ".." + endsOn + " " + status + "]";
    }
}
