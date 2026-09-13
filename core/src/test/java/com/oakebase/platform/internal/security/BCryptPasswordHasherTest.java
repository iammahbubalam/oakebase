package com.oakebase.platform.internal.security;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("BCrypt password hasher")
class BCryptPasswordHasherTest {

    private final BCryptPasswordHasher hasher = new BCryptPasswordHasher();

    @Test
    @DisplayName("a hash verifies against the password that made it")
    void roundTrips() {
        assertThat(hasher.matches("hunter2", hasher.hash("hunter2"))).isTrue();
    }

    @Test
    @DisplayName("rejects a different password")
    void rejectsWrong() {
        assertThat(hasher.matches("hunter3", hasher.hash("hunter2"))).isFalse();
    }

    @Test
    @DisplayName("hashing the same password twice gives different hashes")
    void isSalted() {
        // Identical hashes would mean an unsalted scheme, where one rainbow table breaks every
        // account at once and two users sharing a password are visible in the table.
        assertThat(hasher.hash("hunter2")).isNotEqualTo(hasher.hash("hunter2"));
    }

    @Test
    @DisplayName("uses cost 12, which is recorded in the hash itself")
    void usesCost12() {
        // The cost travels with each hash, which is what makes raising it later a non-event: old
        // and new hashes verify side by side and accounts re-hash as people sign in.
        assertThat(hasher.hash("hunter2")).startsWith("$2a$12$");
    }

    @Test
    @DisplayName("the hash never contains the password")
    void leaksNothing() {
        assertThat(hasher.hash("hunter2")).doesNotContain("hunter2");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "a", "ab", "abc", "abcd"})
    @DisplayName("refuses a password below five characters")
    void enforcesMinimum(String tooShort) {
        // Five is the owner's decision, shorter than any published recommendation. Recorded rather
        // than argued — lockout after five attempts is what carries the weight instead.
        assertThatThrownBy(() -> hasher.hash(tooShort))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode())
                .isEqualTo(CommonError.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("accepts exactly five characters")
    void acceptsTheMinimum() {
        assertThatCode(() -> hasher.hash("abcde")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("refuses a password past 72 bytes, which BCrypt would silently truncate")
    void refusesOverlong() {
        // Without this, a 200-character passphrase is no stronger than its first 72 bytes, and two
        // long passwords sharing a prefix both verify against the same hash.
        assertThatThrownBy(() -> hasher.hash("a".repeat(73)))
                .isInstanceOf(DomainException.class)
                .hasMessageContaining("72");
    }

    @Test
    @DisplayName("counts bytes, not characters — Bangla is three bytes each")
    void countsBytes() {
        // 30 Bangla characters is 90 bytes. Counting characters would let this through and then
        // silently ignore the last 18 bytes of it.
        String bangla = "ক".repeat(30);

        assertThat(bangla).hasSize(30);
        assertThatThrownBy(() -> hasher.hash(bangla))
                .isInstanceOf(DomainException.class)
                .hasMessageContaining("90");
    }

    @Test
    @DisplayName("a null or malformed stored hash is a failed match, not an exception")
    void toleratesBadInput() {
        // This answers a login. Throwing here would turn a corrupt row into a 500 that tells the
        // caller something is different about this account.
        assertThat(hasher.matches("hunter2", null)).isFalse();
        assertThat(hasher.matches(null, hasher.hash("hunter2"))).isFalse();
        assertThat(hasher.matches("hunter2", "not-a-bcrypt-hash")).isFalse();
    }
}
