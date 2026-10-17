package com.oakebase.identity.domain;

import com.oakebase.identity.internal.domain.PasswordPolicy;
import com.oakebase.platform.api.error.DomainException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Every rule of the password policy (core plan 33, F-011), with no Spring and no database. */
@DisplayName("PasswordPolicy")
class PasswordPolicyTest {

    private static final String USER = "rahim.uddin";

    private static String broken(String password) {
        return PasswordPolicy.violation(password, USER).orElse("");
    }

    @ParameterizedTest(name = "\"{0}\" is acceptable")
    @ValueSource(strings = {"correct-horse", "blue-lamp-42-river", "Tr0ub4dor&3x", "দুধ-বিক্রয়-২০২৬", "a1b2c3d4", "nine-chars", "xxxxxxxxy"})
    @DisplayName("accepts a password that is long enough and not obviously guessable")
    void accepts(String password) {
        assertThat(PasswordPolicy.violation(password, USER)).as(password).isEmpty();
    }

    @Test
    @DisplayName("under 8 characters is refused, and 8 is the first length accepted")
    void minimumLength() {
        assertThat(broken("abc1234")).contains("at least 8 characters");
        assertThat(broken("")).contains("at least 8 characters");
        assertThat(PasswordPolicy.violation(null, USER)).isPresent();
        assertThat(PasswordPolicy.violation("kz4q9wpd", USER)).isEmpty();
    }

    @Test
    @DisplayName("over 72 bytes is refused, counting bytes not characters: 30 Bangla letters are 90 bytes")
    void maximumBytes() {
        assertThat(PasswordPolicy.violation("a".repeat(36) + "b".repeat(36), USER)).isEmpty();          // 72 bytes
        assertThat(broken("a".repeat(36) + "b".repeat(37))).contains("at most 72 bytes");                  // 73 bytes
        String bangla = "দ".repeat(30);                                                                      // 30 characters, 90 bytes
        assertThat(bangla.length()).isEqualTo(30);
        assertThat(broken(bangla)).contains("at most 72 bytes").contains("90 given");
    }

    @Test
    @DisplayName("must not contain the username, in any case, once the username is long enough to mean something")
    void notTheUsername() {
        assertThat(broken("my-RAHIM.uddin-pass")).contains("username");
        assertThat(PasswordPolicy.violation("my-ab-password-1", "ab")).as("a two-letter username is too short to forbid").isEmpty();
        assertThat(PasswordPolicy.violation("kz4q9wpd", null)).isEmpty();
    }

    @ParameterizedTest(name = "\"{0}\" is a single repeated character")
    @ValueSource(strings = {"aaaaaaaa", "11111111", "!!!!!!!!!!", "ZZZZZZZZZZZZ"})
    void repeated(String password) {
        assertThat(broken(password)).contains("repeated character");
    }

    @ParameterizedTest(name = "\"{0}\" is a plain run")
    @ValueSource(strings = {"12345678", "123456789", "1234567890", "87654321", "0987654321", "abcdefgh", "ABCDEFGHIJ", "hgfedcba"})
    void plainRuns(String password) {
        assertThat(broken(password)).contains("plain run");
    }

    @ParameterizedTest(name = "\"{0}\" is a common password")
    @CsvSource({"Password", "password123", "PASSWORD!!!", "Passw0rd", "2024password", "qwertyuiop", "Welcome1", "letmein99", "Oakebase#1", "Administrator"})
    @DisplayName("refuses the passwords everybody uses, ignoring case and digits or symbols at the ends")
    void common(String password) {
        assertThat(broken(password)).as(password).contains("commonly used");
    }

    @Test
    @DisplayName("a common word inside a longer passphrase is fine - only the whole password is compared")
    void commonWordInsideALongerPassphraseIsFine() {
        assertThat(PasswordPolicy.violation("my-password-is-a-long-sentence", USER)).isEmpty();
        assertThat(PasswordPolicy.violation("welcome-to-the-dairy-2026", USER)).isEmpty();
    }

    @Test
    @DisplayName("require() throws IDENTITY.PASSWORD_TOO_WEAK with the rule in the message and the limits in the details; an acceptable password passes silently")
    void requireThrowsTheNamedError() {
        assertThatThrownBy(() -> PasswordPolicy.require("short", USER))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> {
                    DomainException de = (DomainException) e;
                    assertThat(de.errorCode().code()).isEqualTo("IDENTITY.PASSWORD_TOO_WEAK");
                    assertThat(de.getMessage()).contains("at least 8 characters");
                    assertThat(de.details()).containsEntry("minimumLength", 8).containsEntry("maximumBytes", 72);
                });
        assertThatCode(() -> PasswordPolicy.require("correct-horse", USER)).doesNotThrowAnyException();
    }
}
