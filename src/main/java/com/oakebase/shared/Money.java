package com.oakebase.shared;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Objects;

/**
 * A monetary amount in a single currency.
 *
 * <p>Stored at scale {@value #SCALE} so intermediate arithmetic does not lose paise; round to
 * {@link #forPresentation()} only at the edges. There is no {@code double} anywhere in this type,
 * and there must not be one anywhere it is used — the boundary test enforces that.
 *
 * <p>V1 is BDT-only. The currency code exists so that adding a second currency later is a data
 * change rather than a schema migration; it is not an invitation to build FX handling.
 *
 * <p>See spec §7.2.
 */
public record Money(BigDecimal amount, String currencyCode) implements Comparable<Money> {

    /** Storage scale. Matches {@code NUMERIC(19,4)} in the schema. */
    public static final int SCALE = 4;

    /** Scale used when presenting or settling an amount. */
    public static final int PRESENTATION_SCALE = 2;

    public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

    public static final String BDT = "BDT";

    public static final Money ZERO = Money.of(BigDecimal.ZERO, BDT);

    public Money {
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(currencyCode, "currencyCode");
        if (currencyCode.length() != 3) {
            throw new IllegalArgumentException("currency code must be 3 characters: " + currencyCode);
        }
        currencyCode = currencyCode.toUpperCase(Locale.ROOT);
        amount = amount.setScale(SCALE, ROUNDING);
    }

    public static Money of(BigDecimal amount, String currencyCode) {
        return new Money(amount, currencyCode);
    }

    public static Money of(String amount, String currencyCode) {
        return new Money(new BigDecimal(amount), currencyCode);
    }

    /** Convenience for the only currency V1 actually uses. */
    public static Money bdt(String amount) {
        return of(amount, BDT);
    }

    public static Money bdt(long amount) {
        return of(BigDecimal.valueOf(amount), BDT);
    }

    public static Money zero(String currencyCode) {
        return of(BigDecimal.ZERO, currencyCode);
    }

    public Money add(Money other) {
        return new Money(amount.add(sameCurrency(other).amount), currencyCode);
    }

    public Money subtract(Money other) {
        return new Money(amount.subtract(sameCurrency(other).amount), currencyCode);
    }

    /** Multiply by a dimensionless factor — a quantity, a tax rate, a discount fraction. */
    public Money multiply(BigDecimal factor) {
        return new Money(amount.multiply(Objects.requireNonNull(factor, "factor")), currencyCode);
    }

    public Money multiply(Quantity quantity) {
        return multiply(quantity.value());
    }

    /**
     * Divide by a dimensionless divisor. Rounds at {@link #SCALE}, so this is lossy by
     * construction — never use it to split an amount that must sum back exactly. For that,
     * allocate the remainder explicitly.
     */
    public Money divide(BigDecimal divisor) {
        Objects.requireNonNull(divisor, "divisor");
        if (divisor.signum() == 0) {
            throw new ArithmeticException("division by zero");
        }
        return new Money(amount.divide(divisor, SCALE, ROUNDING), currencyCode);
    }

    public Money negate() {
        return new Money(amount.negate(), currencyCode);
    }

    public Money abs() {
        return new Money(amount.abs(), currencyCode);
    }

    public boolean isZero() {
        return amount.signum() == 0;
    }

    public boolean isPositive() {
        return amount.signum() > 0;
    }

    public boolean isNegative() {
        return amount.signum() < 0;
    }

    /** The amount rounded for display or settlement. Never persist this. */
    public BigDecimal forPresentation() {
        return amount.setScale(PRESENTATION_SCALE, ROUNDING);
    }

    @Override
    public int compareTo(Money other) {
        return amount.compareTo(sameCurrency(other).amount);
    }

    private Money sameCurrency(Money other) {
        Objects.requireNonNull(other, "other");
        if (!currencyCode.equals(other.currencyCode)) {
            throw new IllegalArgumentException(
                    "currency mismatch: " + currencyCode + " vs " + other.currencyCode);
        }
        return other;
    }

    @Override
    public String toString() {
        return forPresentation() + " " + currencyCode;
    }
}
