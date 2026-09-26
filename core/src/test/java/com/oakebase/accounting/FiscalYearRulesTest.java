package com.oakebase.accounting;

import com.oakebase.accounting.api.type.FiscalStatus;
import com.oakebase.accounting.internal.domain.FiscalPeriod;
import com.oakebase.accounting.internal.domain.FiscalYear;
import com.oakebase.platform.api.error.DomainException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Aggregate invariants for {@code FiscalYear} / {@code FiscalPeriod}, no database. */
@DisplayName("fiscal year aggregate")
class FiscalYearRulesTest {

    private static final UUID ORG = UUID.randomUUID();

    @Test
    @DisplayName("a July start generates 12 contiguous monthly periods covering the year")
    void generatesTwelvePeriods() {
        FiscalYear year = FiscalYear.open(ORG, LocalDate.of(2026, 7, 1));

        assertThat(year.getStartsOn()).isEqualTo(LocalDate.of(2026, 7, 1));
        assertThat(year.getEndsOn()).isEqualTo(LocalDate.of(2027, 6, 30));
        assertThat(year.getLabel()).isEqualTo("2026-2027");
        assertThat(year.getStatus()).isEqualTo(FiscalStatus.OPEN);

        List<FiscalPeriod> periods = year.getPeriods();
        assertThat(periods).hasSize(12);
        assertThat(periods.get(0).getStartsOn()).isEqualTo(LocalDate.of(2026, 7, 1));
        assertThat(periods.get(0).getEndsOn()).isEqualTo(LocalDate.of(2026, 7, 31));
        assertThat(periods.get(11).getStartsOn()).isEqualTo(LocalDate.of(2027, 6, 1));
        assertThat(periods.get(11).getEndsOn()).isEqualTo(LocalDate.of(2027, 6, 30));

        for (int i = 0; i < 12; i++) {
            assertThat(periods.get(i).getPeriodNo()).isEqualTo((short) (i + 1));
            assertThat(periods.get(i).getStatus()).isEqualTo(FiscalStatus.OPEN);
            if (i > 0) {
                assertThat(periods.get(i).getStartsOn())
                        .isEqualTo(periods.get(i - 1).getEndsOn().plusDays(1));
            }
        }
    }

    @Test
    @DisplayName("a calendar-year start (month 1) is labelled by the single year")
    void calendarYearLabel() {
        FiscalYear year = FiscalYear.open(ORG, LocalDate.of(2026, 1, 1));
        assertThat(year.getEndsOn()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(year.getLabel()).isEqualTo("2026");
    }

    @Test
    @DisplayName("periods report whether a date falls inside them, both ends inclusive")
    void periodContainsDate() {
        FiscalPeriod july = FiscalYear.open(ORG, LocalDate.of(2026, 7, 1)).getPeriods().get(0);
        assertThat(july.contains(LocalDate.of(2026, 7, 1))).isTrue();
        assertThat(july.contains(LocalDate.of(2026, 7, 31))).isTrue();
        assertThat(july.contains(LocalDate.of(2026, 8, 1))).isFalse();
    }

    @Test
    @DisplayName("close stamps the actor and refuses a second close; reopen clears it")
    void closeThenReopen() {
        FiscalPeriod period = FiscalYear.open(ORG, LocalDate.of(2026, 7, 1)).getPeriods().get(2);
        UUID actor = UUID.randomUUID();

        period.close(actor);
        assertThat(period.getStatus()).isEqualTo(FiscalStatus.CLOSED);
        assertThat(period.isOpen()).isFalse();
        assertThat(period.getClosedAt()).isNotNull();
        assertThat(period.getClosedBy()).isEqualTo(actor);

        assertThatThrownBy(() -> period.close(actor))
                .isInstanceOf(DomainException.class)
                .hasMessageContaining("already closed");

        period.reopen();
        assertThat(period.getStatus()).isEqualTo(FiscalStatus.OPEN);
        assertThat(period.getClosedAt()).isNull();
        assertThat(period.getClosedBy()).isNull();

        assertThatThrownBy(period::reopen)
                .isInstanceOf(DomainException.class)
                .hasMessageContaining("already open");
    }

    @Test
    @DisplayName("requires an organization and a start date")
    void organizationAndStartRequired() {
        assertThatThrownBy(() -> FiscalYear.open(null, LocalDate.of(2026, 7, 1)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> FiscalYear.open(ORG, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("the year containing a date starts on the 1st of the start month, this year or last")
    void startContaining() {
        assertThat(FiscalYear.startContaining(LocalDate.of(2026, 9, 26), 7)).isEqualTo(LocalDate.of(2026, 7, 1));
        assertThat(FiscalYear.startContaining(LocalDate.of(2026, 7, 1), 7)).isEqualTo(LocalDate.of(2026, 7, 1));
        assertThat(FiscalYear.startContaining(LocalDate.of(2026, 6, 30), 7)).isEqualTo(LocalDate.of(2025, 7, 1));
        assertThat(FiscalYear.startContaining(LocalDate.of(2026, 3, 10), 1)).isEqualTo(LocalDate.of(2026, 1, 1));
    }
}
