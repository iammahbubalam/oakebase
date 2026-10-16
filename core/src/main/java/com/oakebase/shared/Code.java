package com.oakebase.shared;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A short business key: {@code KFL}, {@code DHK}, {@code WH1}.
 *
 * <p>Distinct from a primary key. The id is plumbing nobody reads; a code is chosen by a human,
 * printed on documents, and quoted over the phone. It appears inside document numbers
 * ({@code SO-DHK-2026-000042}), which is why every aggregate that owns one treats it as
 * <strong>immutable</strong> — changing it would orphan every document that already quotes it.
 *
 * <p>A type rather than a {@code String} because the same three rules — upper-case, no spaces,
 * bounded length — are wanted by organization, org unit, location, product, category, unit of
 * measure, partner and account. Written once here, they cannot drift apart.
 *
 * <p>Persisted as a plain {@code varchar} through {@code CodeConverter}, so the column is
 * indistinguishable from a string column and stays queryable from SQL. Serialised as a bare JSON
 * string for the same reason — {@code "DHK"}, not {@code {"value":"DHK"}} — so the wrapper type is
 * invisible to clients and could be removed without breaking them.
 */
public record Code(String value) implements Comparable<Code> {

    public static final int MAX_LENGTH = 20;

    /** Letters, digits, hyphen and underscore. No spaces — codes end up in document numbers. */
    private static final Pattern VALID = Pattern.compile("^[A-Z0-9][A-Z0-9_-]*$");

    public Code {
        value = Text.required(value, "code").toUpperCase(Locale.ROOT);
        Text.atMost(value, MAX_LENGTH, "code");
        if (!VALID.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    "code must start alphanumeric and contain only A-Z, 0-9, '-' or '_': " + value);
        }
    }

    @JsonCreator
    public static Code of(String value) {
        return new Code(value);
    }

    @JsonValue
    @Override
    public String value() {
        return value;
    }

    @Override
    public int compareTo(Code other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
