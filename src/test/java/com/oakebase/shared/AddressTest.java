package com.oakebase.shared;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Value-object behaviour, with no database and no Spring. Runs in the fast loop.
 *
 * <p>{@link AddressEmbeddableIT} proves it persists; this proves it behaves.
 */
@DisplayName("Address")
class AddressTest {

    @Test
    @DisplayName("upper-cases the country code")
    void upperCasesCountry() {
        assertThat(new Address(null, null, null, null, null, "bd").country()).isEqualTo("BD");
        assertThat(new Address(null, null, null, null, null, " bd ").country()).isEqualTo("BD");
    }

    @Test
    @DisplayName("trims surrounding whitespace")
    void trims() {
        Address address = new Address("  12 Gulshan Ave  ", null, " Dhaka ", null, " 1212 ", "BD");

        assertThat(address.line1()).isEqualTo("12 Gulshan Ave");
        assertThat(address.city()).isEqualTo("Dhaka");
        assertThat(address.postalCode()).isEqualTo("1212");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "\t", "\n"})
    @DisplayName("treats a blank component as absent")
    void blankBecomesNull(String blank) {
        Address address = new Address(blank, blank, blank, blank, blank, blank);

        assertThat(address.line1()).isNull();
        assertThat(address.country()).isNull();
        assertThat(address.isEmpty()).isTrue();
    }

    @Test
    @DisplayName("empty() has no components")
    void empty() {
        assertThat(Address.empty().isEmpty()).isTrue();
        assertThat(Address.empty().toSingleLine()).isEmpty();
    }

    @Test
    @DisplayName("of() applies the default country")
    void ofDefaultsCountry() {
        Address address = Address.of("12 Gulshan Ave", "Dhaka", "Dhaka", "1212");

        assertThat(address.country()).isEqualTo(Address.DEFAULT_COUNTRY);
        assertThat(address.line2()).isNull();
        assertThat(address.isEmpty()).isFalse();
    }

    @Test
    @DisplayName("equality is by value, and normalisation makes it stable")
    void valueEquality() {
        // The point of normalising in the constructor: two addresses that differ only in
        // whitespace or casing are the same address, and must compare equal.
        assertThat(new Address(" 12 Ave ", null, "Dhaka", null, null, "bd"))
                .isEqualTo(new Address("12 Ave", null, "Dhaka", null, null, "BD"));
    }

    @Test
    @DisplayName("renders a single line, skipping absent components")
    void singleLine() {
        assertThat(Address.of("12 Gulshan Ave", "Dhaka", "Dhaka", "1212").toSingleLine())
                .isEqualTo("12 Gulshan Ave, Dhaka, Dhaka, 1212, BD");
    }
}
