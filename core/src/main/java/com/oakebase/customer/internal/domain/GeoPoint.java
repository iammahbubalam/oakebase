package com.oakebase.customer.internal.domain;

import com.oakebase.platform.api.error.DomainException;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.math.RoundingMode;

import static com.oakebase.customer.internal.error.CustomerError.GEO_POINT_INVALID;

/**
 * A place on the earth in decimal degrees (core plan 31) - a value, valid or not constructed. Exact decimals,
 * never floating point (the project's rule for anything that is compared and stored), rounded to six places
 * (about a tenth of a metre, more than any phone delivers).
 *
 * <p>Refuses what cannot be a customer's door: a latitude outside -90..90, a longitude outside -180..180, a missing
 * half, and exactly (0, 0) - "null island", the point a client sends when it has no location yet. The database
 * repeats every one of these as a CHECK, so a second writer cannot get around them.
 */
public record GeoPoint(BigDecimal latitude, BigDecimal longitude) {

    /** Decimal places kept - the column's scale. */
    public static final int SCALE = 6;

    private static final BigDecimal MAX_ACCURACY_METERS = new BigDecimal("100000");

    /** Far beyond any real coordinate, small enough to be a cheap comparison - see the constructor. */
    private static final BigDecimal COARSE_BOUND = BigDecimal.valueOf(1000);

    public GeoPoint {
        if (latitude == null || longitude == null) {
            throw invalid("latitude and longitude are both required");
        }
        // Before any rescaling: BigDecimal.setScale on a value such as 1e99999999 expands it digit by digit and can pin a
        // CPU for tens of seconds, so an absurd magnitude is refused by a comparison (which looks at the exponent) first.
        if (latitude.abs().compareTo(COARSE_BOUND) > 0 || longitude.abs().compareTo(COARSE_BOUND) > 0) {
            throw invalid("latitude and longitude must be within -90..90 and -180..180");
        }
        latitude = latitude.setScale(SCALE, RoundingMode.HALF_UP);
        longitude = longitude.setScale(SCALE, RoundingMode.HALF_UP);
        if (latitude.abs().compareTo(BigDecimal.valueOf(90)) > 0) {
            throw invalid("latitude " + latitude.toPlainString() + " is outside -90..90");
        }
        if (longitude.abs().compareTo(BigDecimal.valueOf(180)) > 0) {
            throw invalid("longitude " + longitude.toPlainString() + " is outside -180..180");
        }
        if (latitude.signum() == 0 && longitude.signum() == 0) {
            throw invalid("(0, 0) is not a location - it is what a missing location looks like");
        }
    }

    /**
     * The reported accuracy radius in metres, rounded to one place; {@code null} stays {@code null} (a typed or
     * picked point has none).
     */
    public static @Nullable BigDecimal accuracy(@Nullable BigDecimal meters) {
        if (meters == null) {
            return null;
        }
        if (meters.signum() < 0 || meters.compareTo(MAX_ACCURACY_METERS) > 0) {
            throw invalid("accuracy " + meters.toPlainString() + " m is outside 0..100000");
        }
        return meters.setScale(1, RoundingMode.HALF_UP);
    }

    /** {@code latitude,longitude} with all six places - how the audit trail writes a point. */
    public String text() {
        return latitude.toPlainString() + "," + longitude.toPlainString();
    }

    private static DomainException invalid(String reason) {
        return new DomainException(GEO_POINT_INVALID, "Invalid map location: " + reason + ".");
    }
}
