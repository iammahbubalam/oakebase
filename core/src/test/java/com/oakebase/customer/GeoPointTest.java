package com.oakebase.customer;

import com.oakebase.customer.internal.domain.GeoPoint;
import com.oakebase.platform.api.error.DomainException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The rules of a map point (core plan 31): what can be a customer's door, and what is only a mistake. No Spring, no database. */
@DisplayName("GeoPoint")
class GeoPointTest {

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    private static void refused(Runnable construct) {
        assertThatThrownBy(construct::run)
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("CUSTOMER.GEO_POINT_INVALID");
    }

    @ParameterizedTest(name = "{0}, {1} is a place")
    @CsvSource({"23.7806,90.4150", "-33.8688,151.2093", "90,180", "-90,-180", "0.000001,0", "0,-0.000001", "22.3261,91.8123"})
    @DisplayName("accepts any real place, including the poles, the date line and a point on only one axis' zero")
    void accepts(String latitude, String longitude) {
        GeoPoint point = new GeoPoint(d(latitude), d(longitude));
        assertThat(point.latitude().scale()).isEqualTo(6);
        assertThat(point.longitude().scale()).isEqualTo(6);
    }

    @ParameterizedTest(name = "{0}, {1} is not a place")
    @CsvSource({"90.000001,0", "-90.000001,10", "10,180.000001", "10,-180.000001", "91,0", "0,181", "1000,1000"})
    @DisplayName("refuses a latitude beyond ±90 or a longitude beyond ±180")
    void refusesOutOfRange(String latitude, String longitude) {
        refused(() -> new GeoPoint(d(latitude), d(longitude)));
    }

    @Test
    @DisplayName("refuses an absurd magnitude at once instead of expanding it: 1e99999999 must not cost a CPU for half a minute")
    void refusesAnAbsurdMagnitudeQuickly() {
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(2), () -> {
            refused(() -> new GeoPoint(d("1e99999999"), d("1")));
            refused(() -> new GeoPoint(d("1"), d("-1e99999999")));
            refused(() -> new GeoPoint(d("1001"), d("1")));
        });
    }

    @Test
    @DisplayName("refuses (0, 0): it is what a client sends when it has no location, not a place a customer is")
    void refusesNullIsland() {
        refused(() -> new GeoPoint(d("0"), d("0")));
        refused(() -> new GeoPoint(d("0.0000001"), d("-0.0000004")));   // rounds to (0, 0) at six places
    }

    @Test
    @DisplayName("refuses half a point")
    void refusesHalf() {
        refused(() -> new GeoPoint(null, d("90.4")));
        refused(() -> new GeoPoint(d("23.7"), null));
    }

    @Test
    @DisplayName("rounds a phone's fifteen decimals to six, half up, and keeps exact decimals (never a floating point)")
    void roundsToSixPlaces() {
        GeoPoint point = new GeoPoint(d("23.780600123456789"), d("90.415049999999"));
        assertThat(point.latitude()).isEqualByComparingTo("23.780600");
        assertThat(point.longitude()).isEqualByComparingTo("90.415050");
        assertThat(new GeoPoint(d("1.0000005"), d("2.0000004")).latitude()).isEqualByComparingTo("1.000001");
    }

    @Test
    @DisplayName("text() is latitude,longitude with all six places - how the audit trail writes a point")
    void text() {
        assertThat(new GeoPoint(d("23.7806"), d("90.415")).text()).isEqualTo("23.780600,90.415000");
    }

    @Test
    @DisplayName("accuracy: none stays none, 0..100000 m is kept to one decimal, anything else is refused")
    void accuracy() {
        assertThat(GeoPoint.accuracy(null)).isNull();
        assertThat(GeoPoint.accuracy(d("12.34"))).isEqualByComparingTo("12.3");
        assertThat(GeoPoint.accuracy(d("0"))).isEqualByComparingTo("0");
        assertThat(GeoPoint.accuracy(d("100000"))).isEqualByComparingTo("100000");
        refused(() -> GeoPoint.accuracy(d("-0.1")));
        refused(() -> GeoPoint.accuracy(d("100000.1")));
    }
}
