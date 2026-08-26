package com.oakebase.shared;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Code")
class CodeTest {

    @ParameterizedTest
    @ValueSource(strings = {"dhk", " dhk ", "DHK"})
    @DisplayName("normalises to upper case and trims")
    void normalises(String raw) {
        assertThat(Code.of(raw)).isEqualTo(Code.of("DHK"));
        assertThat(Code.of(raw).value()).isEqualTo("DHK");
    }

    @ParameterizedTest
    @ValueSource(strings = {"WH-1", "WH_1", "A1", "0X"})
    @DisplayName("allows letters, digits, hyphen and underscore")
    void allowsSafeCharacters(String raw) {
        assertThat(Code.of(raw).value()).isEqualTo(raw.toUpperCase());
    }

    @ParameterizedTest
    @ValueSource(strings = {"WH 1", "WH/1", "WH.1", "-WH", "_WH", "WH#1"})
    @DisplayName("rejects anything that would break a document number")
    void rejectsUnsafeCharacters(String raw) {
        // Codes are interpolated into SO-DHK-2026-000042. A space or a slash there is a defect
        // that only shows up on a printed invoice.
        assertThatThrownBy(() -> Code.of(raw)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    @DisplayName("rejects blank")
    void rejectsBlank(String raw) {
        assertThatThrownBy(() -> Code.of(raw))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be blank");
    }

    @Test
    @DisplayName("rejects null")
    void rejectsNull() {
        assertThatThrownBy(() -> Code.of(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("rejects longer than the column")
    void rejectsTooLong() {
        assertThatThrownBy(() -> Code.of("A".repeat(Code.MAX_LENGTH + 1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at most");
    }

    @Test
    @DisplayName("sorts and prints as its value")
    void ordering() {
        assertThat(Code.of("AAA")).isLessThan(Code.of("BBB"));
        assertThat(Code.of("DHK")).hasToString("DHK");
    }
}
