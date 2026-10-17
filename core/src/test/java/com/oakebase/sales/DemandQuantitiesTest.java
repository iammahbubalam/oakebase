package com.oakebase.sales;

import com.oakebase.sales.internal.domain.DemandQuantities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** The arithmetic of the next-day demand view (core plan 30): no Spring, no database. */
@DisplayName("DemandQuantities")
class DemandQuantitiesTest {

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    private static DemandQuantities of(String subscription, String drafted, String committed) {
        return new DemandQuantities(d(subscription), d(drafted), d(committed));
    }

    @Test
    @DisplayName("needs stock = subscription + drafted; committed orders already hold their stock and are not asked of the shelf again")
    void needsStockExcludesCommitted() {
        assertThat(of("25", "10", "40").needsStock()).isEqualByComparingTo("35");
        assertThat(of("0", "0", "40").needsStock()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("shortfall is what the shelf cannot cover, never negative")
    void shortfall() {
        assertThat(of("25", "10", "0").shortfall(d("20"))).isEqualByComparingTo("15");
        assertThat(of("25", "10", "0").shortfall(d("35"))).isEqualByComparingTo("0");
        assertThat(of("25", "10", "0").shortfall(d("500"))).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("a deficit already on the shelf (available below zero after a recorded loss) does not make tomorrow's want bigger")
    void negativeAvailableCountsAsZero() {
        assertThat(of("30", "0", "0").shortfall(d("-5"))).isEqualByComparingTo("30");
        assertThat(of("30", "0", "0").shortfall(d("0"))).isEqualByComparingTo("30");
    }

    @Test
    @DisplayName("nothing wanted means nothing short, even with an empty shelf")
    void nothingWantedNothingShort() {
        assertThat(of("0", "0", "0").shortfall(d("0"))).isEqualByComparingTo("0");
        assertThat(of("0", "0", "12").shortfall(d("0"))).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("plus adds each source separately")
    void plus() {
        DemandQuantities sum = DemandQuantities.ofSubscription(d("5")).plus(DemandQuantities.ofOrders(d("3"), d("7")))
                .plus(DemandQuantities.ofSubscription(d("2.5")));
        assertThat(sum.subscription()).isEqualByComparingTo("7.5");
        assertThat(sum.drafted()).isEqualByComparingTo("3");
        assertThat(sum.committed()).isEqualByComparingTo("7");
    }
}
