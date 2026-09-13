package com.oakebase.shared;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Every amount of money in this system passes through this type, and until now none of it was
 * tested. A mutation sweep found it: breaking the currency guard so {@code 10 BDT + 5 USD = 15}
 * left the whole suite green.
 *
 * <p>These tests target the behaviour that mutation showed was unprotected — the currency guard
 * and scale normalisation — plus the arithmetic and rounding around them.
 */
@DisplayName("Money")
class MoneyTest {

    @Nested
    @DisplayName("currency")
    class Currency {

        @Test
        @DisplayName("refuses to add a different currency")
        void addRejectsMismatch() {
            // The mutation that survived. Silently adding BDT to USD produces a number that looks
            // right, posts to the ledger, and is wrong by the exchange rate.
            assertThatThrownBy(() -> Money.bdt("10").add(Money.of("5", "USD")))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("currency mismatch");
        }

        @Test
        @DisplayName("refuses to subtract or compare a different currency")
        void otherOperationsRejectMismatch() {
            Money bdt = Money.bdt("10");
            Money usd = Money.of("5", "USD");

            assertThatThrownBy(() -> bdt.subtract(usd)).hasMessageContaining("currency mismatch");
            assertThatThrownBy(() -> bdt.compareTo(usd)).hasMessageContaining("currency mismatch");
        }

        @Test
        @DisplayName("normalises the code to upper case")
        void upperCases() {
            assertThat(Money.of("1", "bdt").currencyCode()).isEqualTo("BDT");
        }

        @ParameterizedTest
        @ValueSource(strings = {"B", "BD", "BDTX", ""})
        @DisplayName("rejects anything that is not a three-letter code")
        void rejectsMalformed(String code) {
            assertThatThrownBy(() -> Money.of("1", code))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("same amount in different currencies is not equal")
        void equalityIncludesCurrency() {
            assertThat(Money.of("10", "BDT")).isNotEqualTo(Money.of("10", "USD"));
        }
    }

    @Nested
    @DisplayName("scale")
    class Scale {

        @Test
        @DisplayName("normalises to the storage scale on construction")
        void normalisesScale() {
            // The second mutation that survived. Without this, 10 and 10.00 are different objects
            // that are not equal, and a NUMERIC(19,4) column silently rounds on the way in.
            assertThat(Money.bdt("10").amount().scale()).isEqualTo(Money.SCALE);
            assertThat(Money.bdt("10")).isEqualTo(Money.bdt("10.0000"));
        }

        @Test
        @DisplayName("keeps four decimals so intermediate arithmetic does not lose paise")
        void keepsFourDecimals() {
            // A 15% VAT line on 10.10 is 1.5150. Rounding to 2 here and again at the end
            // compounds; four decimals is why the trial balance still comes to zero.
            Money vat = Money.bdt("10.10").multiply(new BigDecimal("0.15"));

            assertThat(vat.amount()).isEqualByComparingTo("1.5150");
            assertThat(vat.forPresentation()).isEqualByComparingTo("1.52");
        }

        @ParameterizedTest
        @CsvSource({"1.00005, 1.0001", "1.00004, 1.0000", "-1.00005, -1.0001"})
        @DisplayName("rounds half up, including for negatives")
        void roundsHalfUp(String input, String expected) {
            assertThat(Money.bdt(input).amount()).isEqualByComparingTo(expected);
        }
    }

    @Nested
    @DisplayName("arithmetic")
    class Arithmetic {

        @Test
        @DisplayName("adds and subtracts")
        void addSubtract() {
            assertThat(Money.bdt("10").add(Money.bdt("5"))).isEqualTo(Money.bdt("15"));
            assertThat(Money.bdt("10").subtract(Money.bdt("15"))).isEqualTo(Money.bdt("-5"));
        }

        @Test
        @DisplayName("multiplies by a quantity — a line total")
        void multiplyByQuantity() {
            assertThat(Money.bdt("12.50").multiply(Quantity.of("3")))
                    .isEqualTo(Money.bdt("37.50"));
        }

        @Test
        @DisplayName("multiplies by a fractional quantity — 2.5 kg at 80/kg")
        void multiplyByFractionalQuantity() {
            assertThat(Money.bdt("80").multiply(Quantity.of("2.5")))
                    .isEqualTo(Money.bdt("200"));
        }

        @Test
        @DisplayName("refuses to divide by zero")
        void divideByZero() {
            assertThatThrownBy(() -> Money.bdt("10").divide(BigDecimal.ZERO))
                    .isInstanceOf(ArithmeticException.class);
        }

        @Test
        @DisplayName("negate and abs preserve currency")
        void negateAndAbs() {
            Money usd = Money.of("10", "USD");

            assertThat(usd.negate()).isEqualTo(Money.of("-10", "USD"));
            assertThat(usd.negate().abs()).isEqualTo(usd);
        }
    }

    @Nested
    @DisplayName("sign")
    class Sign {

        @Test
        @DisplayName("reports zero, positive and negative")
        void signs() {
            assertThat(Money.bdt("0").isZero()).isTrue();
            assertThat(Money.bdt("1").isPositive()).isTrue();
            assertThat(Money.bdt("-1").isNegative()).isTrue();
        }

        @Test
        @DisplayName("zero is zero at any scale")
        void zeroAtAnyScale() {
            assertThat(Money.bdt("0.0000").isZero()).isTrue();
            assertThat(Money.ZERO.isZero()).isTrue();
        }

        @Test
        @DisplayName("orders by amount")
        void ordering() {
            assertThat(Money.bdt("5")).isLessThan(Money.bdt("10"));
            assertThat(Money.bdt("-5")).isLessThan(Money.bdt("0"));
        }
    }
}
