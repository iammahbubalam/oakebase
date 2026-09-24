package com.oakebase.sales.internal.domain;

import java.math.BigDecimal;

/**
 * The sign rules every quantity and amount in this module's aggregates obeys, stated once.
 *
 * <p>{@link IllegalArgumentException}, not {@code DomainException}: every public caller is already
 * refused earlier by bean validation on its request ({@code @Positive}/{@code @PositiveOrZero}) and
 * by the table's own {@code CHECK}. Reaching one of these means a programming error inside this
 * module, not a caller mistake — the aggregate still refuses it, rather than trusting that every
 * future caller remembers the annotation (rule 17; module-auditor, sixth pass, proved a negative
 * quantity and price were accepted here and only the database stopped them).
 */
final class Amounts {

    private Amounts() {
    }

    /** @return {@code value}, once known to be non-null and strictly greater than zero */
    static BigDecimal requirePositive(BigDecimal value, String name) {
        if (value == null || value.signum() <= 0) {
            throw new IllegalArgumentException(name + " must be positive, was " + value);
        }
        return value;
    }

    /** @return {@code value}, once known to be non-null and not below zero */
    static BigDecimal requireNonNegative(BigDecimal value, String name) {
        if (value == null || value.signum() < 0) {
            throw new IllegalArgumentException(name + " must not be negative, was " + value);
        }
        return value;
    }
}
