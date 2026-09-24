package com.oakebase.customer.internal.domain;

import com.oakebase.platform.api.error.DomainException;

import java.util.regex.Pattern;

import static com.oakebase.customer.internal.error.CustomerError.PHONE_INVALID;

/**
 * The one way a customer's phone number is written down, so "01711-000000", "01711 000 000" and
 * "01711000000" are the same customer at the counter (plan 16): spaces, dashes, dots and brackets
 * dropped, an optional leading {@code +} kept, 6–15 digits.
 */
public final class PhoneNumber {

    private static final Pattern SEPARATORS = Pattern.compile("[\\s\\-.()]");
    private static final Pattern VALID = Pattern.compile("^\\+?[0-9]{6,15}$");

    private PhoneNumber() {
    }

    /** @return the normalized number, or {@code null} for a blank input */
    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = SEPARATORS.matcher(raw.strip()).replaceAll("");
        if (!VALID.matcher(normalized).matches()) {
            throw new DomainException(PHONE_INVALID, "'" + raw + "' is not a phone number");
        }
        return normalized;
    }
}
