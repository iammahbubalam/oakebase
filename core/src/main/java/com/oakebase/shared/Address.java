package com.oakebase.shared;

import org.jspecify.annotations.Nullable;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Locale;

/**
 * A postal address, embedded into whichever table needs one.
 *
 * <p>Exists as a value object because addresses are needed in several places — a location, a
 * customer's billing address, a supplier's shipping address — and six loose columns copied across
 * four tables means six chances to validate them differently. Written once, validated once.
 *
 * <p>Columns default to an {@code address_} prefix. An entity holding more than one address
 * overrides them:
 *
 * <pre>{@code
 * @Embedded
 * @AttributeOverride(name = "line1", column = @Column(name = "billing_address_line1"))
 * private Address billingAddress;
 * }</pre>
 *
 * <p>Every component is nullable — plenty of records have no address, and a partially known
 * address is still worth storing. {@code country} is the exception in spirit: it defaults to
 * {@code BD} at the database level rather than being enforced here.
 *
 * <p>This type carries JPA annotations deliberately. {@code shared} may depend on Jakarta
 * Persistence and Bean Validation; it may not depend on Spring or on any other module.
 */
@Embeddable
public record Address(

        @Size(max = 200)
        @Column(name = "address_line1", length = 200)
        @Nullable String line1,

        @Size(max = 200)
        @Column(name = "address_line2", length = 200)
        @Nullable String line2,

        @Size(max = 100)
        @Column(name = "address_city", length = 100)
        @Nullable String city,

        @Size(max = 100)
        @Column(name = "address_district", length = 100)
        @Nullable String district,

        @Size(max = 20)
        @Column(name = "address_postal_code", length = 20)
        @Nullable String postalCode,

        // ISO 3166-1 alpha-2.
        @Pattern(regexp = "^[A-Z]{2}$", message = "must be an ISO 3166-1 alpha-2 country code")
        @Column(name = "address_country", length = 2)
        @Nullable String country

) {

    public static final String DEFAULT_COUNTRY = "BD";

    /**
     * Normalises on the way in: blank strings become null, and the country code is upper-cased.
     * Hibernate calls this constructor when it materialises a row, so values read back from the
     * database are normalised the same way as values built in code.
     */
    public Address {
        line1 = blankToNull(line1);
        line2 = blankToNull(line2);
        city = blankToNull(city);
        district = blankToNull(district);
        postalCode = blankToNull(postalCode);
        country = country == null || country.isBlank()
                ? null
                : country.trim().toUpperCase(Locale.ROOT);
    }

    /** An address with nothing known about it. Distinct from {@code null} only by convenience. */
    public static Address empty() {
        return new Address(null, null, null, null, null, null);
    }

    public static Address of(String line1, String city, String district, String postalCode) {
        return new Address(line1, null, city, district, postalCode, DEFAULT_COUNTRY);
    }

    /**
     * True when no component is populated.
     *
     * <p>{@code @JsonIgnore} because Jackson would otherwise publish this helper as an
     * {@code "empty"} field in every address on the wire — an internal convenience leaking into
     * the API contract, where a client might start depending on it.
     */
    @JsonIgnore
    public boolean isEmpty() {
        return line1 == null && line2 == null && city == null
                && district == null && postalCode == null && country == null;
    }

    /** Single-line rendering for logs and lists. Not a postal format. */
    @JsonIgnore
    public String toSingleLine() {
        return java.util.stream.Stream.of(line1, line2, city, district, postalCode, country)
                .filter(java.util.Objects::nonNull)
                .reduce((a, b) -> a + ", " + b)
                .orElse("");
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
