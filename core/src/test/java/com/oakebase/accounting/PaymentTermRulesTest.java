package com.oakebase.accounting;

import com.oakebase.accounting.api.view.InstalmentView;
import com.oakebase.accounting.internal.domain.PaymentTerm;
import com.oakebase.accounting.internal.domain.PaymentTerm.TermLine;
import com.oakebase.accounting.internal.error.AccountingError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.shared.Code;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What a payment term is and how it splits a total (core plan 43, X3e), no database. */
@DisplayName("payment term aggregate")
class PaymentTermRulesTest {

    private static final UUID ORG = UUID.randomUUID();
    private static final LocalDate DAY = LocalDate.of(2026, 10, 1);

    private static TermLine line(String percent, int days) {
        return new TermLine(new BigDecimal(percent), days);
    }

    private static PaymentTerm term(TermLine... lines) {
        return PaymentTerm.create(ORG, new Code("T"), "Term", List.of(lines));
    }

    private static void invalid(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(DomainException.class,
                e -> assertThat(e.errorCode()).isEqualTo(AccountingError.PAYMENT_TERM_INVALID));
    }

    // ---------------------------------------------------------------- what a term may be

    @Test
    @DisplayName("net 30 is one line of 100%; half now and half in 30 days is two; both are valid")
    void validTerms() {
        assertThat(term(line("100", 30)).getLines()).hasSize(1);
        assertThat(term(line("50", 0), line("50", 30)).getLines()).hasSize(2);
        assertThat(term(line("33.3333", 0), line("33.3333", 30), line("33.3334", 60)).getLines()).hasSize(3);
    }

    @Test
    @DisplayName("the percents must add up to exactly 100, each above 0 and at most 100 with at most four decimals")
    void percentRules() {
        invalid(() -> term(line("50", 0), line("49.9999", 30)));
        invalid(() -> term(line("50", 0), line("50.0001", 30)));
        invalid(() -> term(line("0", 0), line("100", 30)));
        invalid(() -> term(line("-10", 0), line("110", 30)));
        invalid(() -> term(line("100.0001", 0)));
        invalid(() -> term(line("99.99999", 0), line("0.00001", 5)));
    }

    @Test
    @DisplayName("the days run from 0 to 3650 and strictly increase")
    void dayRules() {
        invalid(() -> term(line("50", 30), line("50", 30)));
        invalid(() -> term(line("50", 30), line("50", 10)));
        invalid(() -> term(line("100", -1)));
        invalid(() -> term(line("100", 3651)));
        assertThat(term(line("100", 3650)).getLines()).hasSize(1);
    }

    @Test
    @DisplayName("between 1 and 12 instalments, and a name")
    void shape() {
        invalid(() -> PaymentTerm.create(ORG, new Code("T"), "Term", List.of()));
        List<TermLine> thirteen = new ArrayList<>();
        for (int i = 0; i < 13; i++) {
            thirteen.add(line(i == 12 ? "7.6924" : "7.6923", i));
        }
        invalid(() -> PaymentTerm.create(ORG, new Code("T"), "Term", thirteen));
        List<TermLine> twelve = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            twelve.add(line(i == 11 ? "8.3337" : "8.3333", i * 30));
        }
        assertThat(PaymentTerm.create(ORG, new Code("T"), "Term", twelve).getLines()).hasSize(12);
        invalid(() -> PaymentTerm.create(ORG, new Code("T"), " ", List.of(line("100", 0))));
        invalid(() -> PaymentTerm.create(ORG, new Code("T"), "x".repeat(101), List.of(line("100", 0))));
    }

    // ---------------------------------------------------------------- how it splits a total

    @Test
    @DisplayName("an even split is exact; the dates are the document's date plus each line's days")
    void evenSplit() {
        List<InstalmentView> schedule = term(line("50", 0), line("50", 30)).schedule(new BigDecimal("700"), DAY);

        assertThat(schedule).extracting(InstalmentView::dueOn).containsExactly(DAY, DAY.plusDays(30));
        assertThat(schedule).extracting(InstalmentView::amount).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("350"), new BigDecimal("350"));
    }

    @Test
    @DisplayName("rounding never loses or invents money: thirds of 100 are 33.3333 + 33.3333 + 33.3334, and the instalments always add up to the total")
    void roundingIsExact() {
        PaymentTerm thirds = term(line("33.3333", 0), line("33.3333", 30), line("33.3334", 60));

        List<InstalmentView> schedule = thirds.schedule(new BigDecimal("100"), DAY);

        assertThat(schedule).extracting(InstalmentView::amount).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("33.3333"), new BigDecimal("33.3333"), new BigDecimal("33.3334"));
        for (String total : new String[]{"0.0001", "0.0002", "0.01", "1", "99.99", "1234567.8901", "7", "333.3333"}) {
            List<InstalmentView> split = thirds.schedule(new BigDecimal(total), DAY);
            assertThat(split.stream().map(InstalmentView::amount).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .as("total " + total).isEqualByComparingTo(total);
            assertThat(split).as("total " + total).allSatisfy(i -> assertThat(i.amount().signum()).isPositive());
            assertThat(split).extracting(InstalmentView::dueOn).as("in due order").isSorted();
        }
    }

    @Test
    @DisplayName("an instalment that rounds to nothing is dropped, so no line is ever empty")
    void tinyTotalsDropInstalments() {
        PaymentTerm uneven = term(line("0.0001", 0), line("99.9999", 30));

        List<InstalmentView> schedule = uneven.schedule(new BigDecimal("1"), DAY);

        assertThat(schedule).as("0.0001% of 1 rounds to 0.0000 and is dropped").hasSize(1);
        assertThat(schedule.getFirst().amount()).isEqualByComparingTo("1");
        assertThat(schedule.getFirst().dueOn()).isEqualTo(DAY.plusDays(30));
        assertThat(term(line("50", 0), line("50", 30)).schedule(new BigDecimal("0.0001"), DAY))
                .extracting(InstalmentView::amount).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("0.0001"));
    }

    @Test
    @DisplayName("a total that is not positive is a programming error, and the last due day is the last line's")
    void guards() {
        PaymentTerm net30 = term(line("100", 30));

        assertThatThrownBy(() -> net30.schedule(BigDecimal.ZERO, DAY)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> net30.schedule(new BigDecimal("-1"), DAY)).isInstanceOf(IllegalArgumentException.class);
        assertThat(term(line("40", 10), line("60", 45)).lastDueOn(DAY)).isEqualTo(DAY.plusDays(45));
    }

    @Test
    @DisplayName("a term can be archived once")
    void archiveOnce() {
        PaymentTerm net30 = term(line("100", 30));
        assertThat(net30.isActive()).isTrue();

        net30.archive();

        assertThat(net30.isActive()).isFalse();
        assertThatThrownBy(net30::archive).isInstanceOf(DomainException.class);
    }
}
