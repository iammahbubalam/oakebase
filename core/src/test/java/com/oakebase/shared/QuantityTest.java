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
 * Every stock number in this system is a {@code Quantity}, and until a mutation sweep found it,
 * none of that was tested — {@code requirePositive} could be neutered with the suite still green.
 *
 * <p>The sign convention matters more than it looks: a movement of {@code -12} is an issue and
 * {@code +12} a receipt, which is what lets returns, wastage and production output be data rather
 * than new features. These tests pin that down.
 */
@DisplayName("Quantity")
class QuantityTest {

    @Nested
    @DisplayName("guards")
    class Guards {

        @ParameterizedTest
        @ValueSource(strings = {"0", "-1", "-0.000001"})
        @DisplayName("requirePositive rejects zero and negatives")
        void requirePositiveRejects(String value) {
            // The mutation that survived. A receipt of zero or a negative "positive" quantity
            // would post to the stock ledger and quietly corrupt the balance.
            assertThatThrownBy(() -> Quantity.of(value).requirePositive())
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("must be positive");
        }

        @Test
        @DisplayName("requirePositive returns the quantity when it is positive")
        void requirePositiveAllows() {
            Quantity ten = Quantity.of("10");
            assertThat(ten.requirePositive()).isSameAs(ten);
        }

        @Test
        @DisplayName("requireNonZero rejects zero but allows a negative")
        void requireNonZero() {
            // A movement of zero is meaningless; a movement of -12 is an issue, and legal.
            assertThatThrownBy(() -> Quantity.ZERO.requireNonZero())
                    .hasMessageContaining("must not be zero");
            assertThat(Quantity.of("-12").requireNonZero()).isEqualTo(Quantity.of("-12"));
        }
    }

    @Nested
    @DisplayName("scale")
    class Scale {

        @Test
        @DisplayName("normalises to six decimals — this business trades in fractional kilograms")
        void normalisesScale() {
            assertThat(Quantity.of("10").value().scale()).isEqualTo(Quantity.SCALE);
            assertThat(Quantity.of("10")).isEqualTo(Quantity.of("10.000000"));
        }

        @Test
        @DisplayName("keeps precision an integer type would lose")
        void keepsFractions() {
            // 250 grams. An int quantity would make this 0 and lose the stock entirely.
            assertThat(Quantity.of("0.25").isPositive()).isTrue();
            assertThat(Quantity.of("0.25").value()).isEqualByComparingTo("0.25");
        }

        @ParameterizedTest
        @CsvSource({"1.0000005, 1.000001", "1.0000004, 1.000000"})
        @DisplayName("rounds half up at the storage scale")
        void roundsHalfUp(String input, String expected) {
            assertThat(Quantity.of(input).value()).isEqualByComparingTo(expected);
        }
    }

    @Nested
    @DisplayName("signed arithmetic")
    class Arithmetic {

        @Test
        @DisplayName("a receipt and an issue sum to the balance")
        void receiptAndIssue() {
            // This is the stock ledger in miniature: signed movements, summed.
            Quantity onHand = Quantity.of("100")
                    .add(Quantity.of("-10"))
                    .add(Quantity.of("-5"));

            assertThat(onHand).isEqualTo(Quantity.of("85"));
        }

        @Test
        @DisplayName("subtracting past zero is allowed here — the stock location decides, not the type")
        void allowsNegativeResult() {
            // Quantity must not enforce non-negativity: whether stock may go below zero is a
            // per-stock location policy, checked by the aggregate that knows the stock location.
            assertThat(Quantity.of("5").subtract(Quantity.of("8")))
                    .isEqualTo(Quantity.of("-3"));
        }

        @Test
        @DisplayName("negate flips an issue into a receipt — how a reversal is built")
        void negate() {
            assertThat(Quantity.of("-12").negate()).isEqualTo(Quantity.of("12"));
            assertThat(Quantity.of("-12").abs()).isEqualTo(Quantity.of("12"));
        }

        @Test
        @DisplayName("multiplies by a factor")
        void multiply() {
            assertThat(Quantity.of("2.5").multiply(new BigDecimal("4")))
                    .isEqualTo(Quantity.of("10"));
        }
    }

    @Nested
    @DisplayName("comparison")
    class Comparison {

        @Test
        @DisplayName("compares availability")
        void comparisons() {
            Quantity requested = Quantity.of("50");
            Quantity available = Quantity.of("12");

            assertThat(requested.isGreaterThan(available)).isTrue();
            assertThat(available.isLessThan(requested)).isTrue();
        }

        @Test
        @DisplayName("zero is zero at any scale")
        void zero() {
            assertThat(Quantity.of("0.000000").isZero()).isTrue();
            assertThat(Quantity.ZERO.isZero()).isTrue();
            assertThat(Quantity.of("0")).isEqualTo(Quantity.ZERO);
        }

        @Test
        @DisplayName("reports sign")
        void signs() {
            assertThat(Quantity.of("1").isPositive()).isTrue();
            assertThat(Quantity.of("-1").isNegative()).isTrue();
        }
    }
}
