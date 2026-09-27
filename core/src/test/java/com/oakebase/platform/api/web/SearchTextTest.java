package com.oakebase.platform.api.web;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("list search text")
class SearchTextTest {

    @Test
    @DisplayName("absent or blank means no filter; otherwise trimmed and lower-cased")
    void normalize() {
        assertThat(SearchText.normalize(null)).isNull();
        assertThat(SearchText.normalize("   ")).isNull();
        assertThat(SearchText.normalize("  Fresh MILK ")).isEqualTo("fresh milk");
    }

    @Test
    @DisplayName("% _ and \\ are escaped, so they match themselves rather than acting as wildcards")
    void escapesWildcards() {
        assertThat(SearchText.prefix("50%_off\\x")).isEqualTo("50\\%\\_off\\\\x%");
        assertThat(SearchText.contains("milk")).isEqualTo("%milk%");
    }

    @Test
    @DisplayName("longer than 100 characters is COMMON.VALIDATION_FAILED")
    void tooLong() {
        assertThat(SearchText.normalize("x".repeat(100))).hasSize(100);
        assertThatThrownBy(() -> SearchText.normalize("x".repeat(101)))
                .isInstanceOfSatisfying(DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonError.VALIDATION_FAILED));
    }
}
