package com.oakebase.sales;

import com.oakebase.platform.api.error.DomainException;
import com.oakebase.sales.internal.domain.DeliveryDates;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The rule about the day a hand-made order is for (core plan 32): no Spring, no database. */
@DisplayName("DeliveryDates")
class DeliveryDatesTest {

    private static final LocalDate ORDER_DAY = LocalDate.of(2026, 9, 22);

    private static void refused(LocalDate deliveryDay) {
        assertThatThrownBy(() -> DeliveryDates.require(ORDER_DAY, deliveryDay))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("SALES.DELIVERY_DATE_INVALID");
    }

    @Test
    @DisplayName("no particular day is always fine: the order belongs to its own day")
    void noDay() {
        assertThatCode(() -> DeliveryDates.require(ORDER_DAY, null)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("the same day, the next day and a day far ahead are accepted")
    void accepted() {
        assertThatCode(() -> DeliveryDates.require(ORDER_DAY, ORDER_DAY)).doesNotThrowAnyException();
        assertThatCode(() -> DeliveryDates.require(ORDER_DAY, ORDER_DAY.plusDays(1))).doesNotThrowAnyException();
        assertThatCode(() -> DeliveryDates.require(ORDER_DAY, ORDER_DAY.plusDays(200))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("a delivery before the order was taken is a typo")
    void beforeTheOrderDay() {
        refused(ORDER_DAY.minusDays(1));
        refused(ORDER_DAY.minusYears(1));
    }

    @Test
    @DisplayName("exactly 366 days after the order is the last accepted day; one more is refused")
    void theUpperBound() {
        assertThat(DeliveryDates.MAX_DAYS_AHEAD).isEqualTo(366);
        assertThatCode(() -> DeliveryDates.require(ORDER_DAY, ORDER_DAY.plusDays(366))).doesNotThrowAnyException();
        refused(ORDER_DAY.plusDays(367));
        refused(ORDER_DAY.plusYears(5));
    }

    @Test
    @DisplayName("the bounds follow the order's day, not today's: a back-dated order is judged against its own date")
    void relativeToTheOrderDay() {
        LocalDate old = LocalDate.of(2020, 1, 1);
        assertThatCode(() -> DeliveryDates.require(old, old.plusDays(10))).doesNotThrowAnyException();
        assertThatThrownBy(() -> DeliveryDates.require(old, LocalDate.of(2021, 6, 1))).isInstanceOf(DomainException.class);
    }
}
