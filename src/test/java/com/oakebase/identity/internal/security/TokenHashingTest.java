package com.oakebase.identity.internal.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("token hashing")
class TokenHashingTest {

    @Test
    @DisplayName("hashes to 64 lower-case hex characters — the width of the column")
    void producesColumnWidthHex() {
        assertThat(TokenHashing.sha256("anything")).hasSize(64).matches("^[0-9a-f]{64}$");
    }

    @Test
    @DisplayName("the same input always hashes the same, or no token would ever match")
    void isStable() {
        assertThat(TokenHashing.sha256("abc")).isEqualTo(TokenHashing.sha256("abc"));
    }

    @Test
    @DisplayName("different inputs hash differently")
    void distinguishesInputs() {
        assertThat(TokenHashing.sha256("abc")).isNotEqualTo(TokenHashing.sha256("abd"));
    }

    @Test
    @DisplayName("a generated token is long, unpredictable and URL-safe")
    void generatesUsableTokens() {
        String first = TokenHashing.newToken();

        assertThat(first)
                .isNotEqualTo(TokenHashing.newToken())
                // 32 bytes base64url without padding.
                .hasSize(43)
                .matches("^[A-Za-z0-9_-]+$");
    }

    /**
     * The reason this test exists.
     *
     * <p>{@code sha256(null)} threw a {@link NullPointerException}, which a {@code catch (Exception)}
     * caught and re-threw as {@code IllegalStateException("SHA-256 unavailable")} — a message that
     * is simply false, that maps to a 500 because {@code IllegalStateException} has no handler, and
     * that sends whoever reads the log hunting a JVM crypto fault which does not exist.
     */
    @Test
    @DisplayName("rejects null with a message that says what is actually wrong")
    void rejectsNullHonestly() {
        assertThatThrownBy(() -> TokenHashing.sha256(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageNotContaining("SHA-256 unavailable")
                .hasMessageContaining("value");
    }
}
