package com.oakebase.shared;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * A quantity of stock, expressed in some unit of measure.
 *
 * <p>Scale {@value #SCALE} because this business trades in fractional kilograms and litres —
 * an integer quantity type would be wrong on day one.
 *
 * <p>Quantities are <em>signed</em>. A stock movement of {@code -12} is an issue and {@code +12}
 * is a receipt; that sign convention is what lets returns, wastage and production output be data
 * rather than new features. Callers that require a positive quantity say so with
 * {@link #requirePositive()}.
 *
 * <p>The unit of measure is deliberately not part of this type. Conversion is the catalog module's
 * job, and a quantity only ever travels alongside the product that gives it meaning.
 *
 * <p>See spec §7.2 and §8.1.
 */
public record Quantity(BigDecimal value) implements Comparable<Quantity> {

    /** Storage scale. Matches {@code NUMERIC(19,6)} in the schema. */
    public static final int SCALE = 6;

    public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

    public static final Quantity ZERO = Quantity.of(BigDecimal.ZERO);

    public Quantity {
        Objects.requireNonNull(value, "value");
        value = value.setScale(SCALE, ROUNDING);
    }

    public static Quantity of(BigDecimal value) {
        return new Quantity(value);
    }

    public static Quantity of(String value) {
        return new Quantity(new BigDecimal(value));
    }

    public static Quantity of(long value) {
        return new Quantity(BigDecimal.valueOf(value));
    }

    public Quantity add(Quantity other) {
        return new Quantity(value.add(required(other).value));
    }

    public Quantity subtract(Quantity other) {
        return new Quantity(value.subtract(required(other).value));
    }

    public Quantity multiply(BigDecimal factor) {
        return new Quantity(value.multiply(Objects.requireNonNull(factor, "factor")));
    }

    public Quantity negate() {
        return new Quantity(value.negate());
    }

    public Quantity abs() {
        return new Quantity(value.abs());
    }

    public boolean isZero() {
        return value.signum() == 0;
    }

    public boolean isPositive() {
        return value.signum() > 0;
    }

    public boolean isNegative() {
        return value.signum() < 0;
    }

    public boolean isGreaterThan(Quantity other) {
        return compareTo(other) > 0;
    }

    public boolean isLessThan(Quantity other) {
        return compareTo(other) < 0;
    }

    /** @throws IllegalArgumentException if this quantity is zero or negative */
    public Quantity requirePositive() {
        if (!isPositive()) {
            throw new IllegalArgumentException("quantity must be positive, was " + value);
        }
        return this;
    }

    /** @throws IllegalArgumentException if this quantity is zero */
    public Quantity requireNonZero() {
        if (isZero()) {
            throw new IllegalArgumentException("quantity must not be zero");
        }
        return this;
    }

    @Override
    public int compareTo(Quantity other) {
        return value.compareTo(required(other).value);
    }

    private static Quantity required(Quantity other) {
        return Objects.requireNonNull(other, "other");
    }

    @Override
    public String toString() {
        return value.stripTrailingZeros().toPlainString();
    }
}
