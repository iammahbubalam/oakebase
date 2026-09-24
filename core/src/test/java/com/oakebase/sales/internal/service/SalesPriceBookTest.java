package com.oakebase.sales.internal.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/** The moment a delivery date's draft is priced at (plan 16) — the rule the human asked for, in all
 *  three of its cases, on a real business time zone. */
@DisplayName("price book: the moment a delivery day is priced at")
class SalesPriceBookTest {

    private static final ZoneId DHAKA = ZoneId.of("Asia/Dhaka"); // +06, no DST
    private static final LocalDate MONDAY = LocalDate.parse("2030-01-07");

    @Test
    @DisplayName("asked before the day: the day's first price (00:00 in the organization's zone)")
    void beforeTheDay() {
        assertThat(SalesPriceBook.momentOn(MONDAY, DHAKA, Instant.parse("2030-01-06T09:00:00Z")))
                .isEqualTo(Instant.parse("2030-01-06T18:00:00Z"));
    }

    @Test
    @DisplayName("asked on the day: the price in force now, so a change made that morning counts")
    void onTheDay() {
        Instant tenInTheMorning = Instant.parse("2030-01-07T04:00:00Z");
        assertThat(SalesPriceBook.momentOn(MONDAY, DHAKA, tenInTheMorning)).isEqualTo(tenInTheMorning);
    }

    @Test
    @DisplayName("asked after the day: the day's last price, never a later day's")
    void afterTheDay() {
        assertThat(SalesPriceBook.momentOn(MONDAY, DHAKA, Instant.parse("2030-01-09T09:00:00Z")))
                .isEqualTo(Instant.parse("2030-01-07T17:59:59.999999Z"));
    }
}
