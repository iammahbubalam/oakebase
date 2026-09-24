package com.oakebase.sales.internal.domain;

import java.math.BigDecimal;

/**
 * The sign rules every quantity and amount in this module's aggregates obeys, stated once.
 *
 * <p>{@link IllegalArgumentException}, not {@code DomainException}: every caller mistake the
 * services know how to name is refused before it gets here — bean validation on the request
 * ({@code @Positive}/{@code @PositiveOrZero}), and in the service for what the request cannot see
 * (a quantity that rounds to zero in the base unit: {@code SALES.QUANTITY_BELOW_BASE_UNIT_PRECISION}).
 * Reaching one of these means a path nobody anticipated, not an expected refusal; the aggregate
 * still refuses it rather than trusting every caller (rule 17; module-auditor, sixth pass, proved a
 * negative quantity and price were accepted here and only the database stopped them).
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
