package com.oakebase.identity.internal.domain;

import com.oakebase.identity.internal.error.IdentityError;
import com.oakebase.platform.api.error.DomainException;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * What a new password must be (core plan 33, shared thread F-011): the quality layer above the hasher's technical limits.
 * Pure, so every rule is tested without a database. Applied where a password is <em>set</em> (creating a user, changing a
 * password) and never at login, so changing a rule can never lock anyone out.
 *
 * <p>The hasher ({@code BCryptPasswordHasher}) already refuses fewer than 5 characters - the owner's setting, made because
 * staff type this on warehouse phones - and more than 72 bytes (BCrypt silently ignores the rest). This policy raises the
 * minimum to {@value #MIN_LENGTH}, NIST's floor, and adds what length alone cannot: not the username, not one repeated
 * character, not a plain sequence, not one of the passwords everybody uses. Account lockout still carries the weight against
 * guessing; there are deliberately no upper/lower/digit/symbol composition rules, which push people to write passwords down.
 *
 * <p>To change the minimum, change {@link #MIN_LENGTH}; the message and the error details follow it.
 */
public final class PasswordPolicy {

    /** NIST's floor, and the lowest the owner's warehouse-phone concern allows without the policy being decorative. */
    public static final int MIN_LENGTH = 8;

    /** BCrypt ignores everything after byte 72, so a longer password would be weaker than it looks. */
    public static final int MAX_BYTES = 72;

    private static final int MIN_USERNAME_LENGTH_TO_CHECK = 3;

    /** The digits going round twice, so any wrap-around run is a substring of one of these. */
    private static final String DIGIT_RUN_UP = "01234567890123456789";
    private static final String DIGIT_RUN_DOWN = "98765432109876543210";

    /**
     * Compared after lower-casing and after dropping digits and symbols at the ends, so {@code Password123!} is
     * {@code password}. A short list on purpose: it catches what is typed first by anyone, and the rest is the lockout's job.
     */
    private static final Set<String> COMMON = Set.of(
            "password", "passw0rd", "p@ssword", "p@ssw0rd", "letmein", "welcome", "admin", "administrator", "changeme",
            "qwerty", "qwertyuiop", "qwertyui", "asdfghjk", "asdfghjkl", "zxcvbnm", "qazwsxedc", "iloveyou", "monkey",
            "dragon", "football", "baseball", "master", "sunshine", "princess", "trustno", "starwars", "superman",
            "batman", "secret", "login", "hello", "test", "testing", "default", "abcdefgh", "abcdefghi", "abcdefghij",
            "oakebase", "bangladesh", "dhaka", "chittagong", "chattogram", "company", "internet", "computer",
            "freedom", "whatever", "shadow", "michael", "jennifer", "ashley", "charlie", "thomas", "jordan", "hunter",
            "access", "flower", "killer", "pepper", "ginger", "summer", "winter", "cookie", "orange", "banana");

    private PasswordPolicy() {
    }

    /** The first rule this password breaks, as a sentence a person can act on, or empty if it is acceptable. */
    public static Optional<String> violation(@Nullable String password, @Nullable String username) {
        if (password == null || password.length() < MIN_LENGTH) {
            return Optional.of("must be at least " + MIN_LENGTH + " characters");
        }
        int bytes = password.getBytes(StandardCharsets.UTF_8).length;
        if (bytes > MAX_BYTES) {
            return Optional.of("must be at most " + MAX_BYTES + " bytes (" + bytes + " given; non-Latin letters take "
                    + "up to three bytes each) - anything longer would be ignored, not hashed");
        }
        String lower = password.toLowerCase(Locale.ROOT);
        if (username != null && username.length() >= MIN_USERNAME_LENGTH_TO_CHECK
                && lower.contains(username.toLowerCase(Locale.ROOT))) {
            return Optional.of("must not contain the username");
        }
        if (lower.chars().distinct().count() == 1) {
            return Optional.of("must not be a single repeated character");
        }
        if (isPlainSequence(lower)) {
            return Optional.of("must not be a plain run such as 12345678 or abcdefgh");
        }
        if (COMMON.contains(lower) || COMMON.contains(trimEnds(lower))) {
            return Optional.of("is one of the most commonly used passwords; choose something less guessable");
        }
        return Optional.empty();
    }

    /** @throws DomainException {@code IDENTITY.PASSWORD_TOO_WEAK} (422) naming the rule broken */
    public static void require(@Nullable String password, @Nullable String username) {
        violation(password, username).ifPresent(reason -> {
            throw new DomainException(IdentityError.PASSWORD_TOO_WEAK,
                    "The password " + reason + ".",
                    Map.of("field", "password", "minimumLength", MIN_LENGTH, "maximumBytes", MAX_BYTES));
        });
    }

    /** Every character one step from the last, all the way up or all the way down: 12345678, abcdefgh, 987654321. */
    private static boolean isPlainSequence(String s) {
        if (s.length() < 2) {
            return false;
        }
        // Digits wrap round: 1234567890 and 0987654321 are as obvious as 12345678.
        if (s.chars().allMatch(Character::isDigit)
                && (DIGIT_RUN_UP.contains(s) || DIGIT_RUN_DOWN.contains(s))) {
            return true;
        }
        int step = s.charAt(1) - s.charAt(0);
        if (Math.abs(step) != 1) {
            return false;
        }
        for (int i = 1; i < s.length(); i++) {
            if (s.charAt(i) - s.charAt(i - 1) != step) {
                return false;
            }
        }
        return true;
    }

    /** Drops digits and symbols from both ends: {@code 2024password!!} and {@code password123} both become {@code password}. */
    private static String trimEnds(String s) {
        int start = 0;
        int end = s.length();
        while (start < end && !Character.isLetter(s.charAt(start))) {
            start++;
        }
        while (end > start && !Character.isLetter(s.charAt(end - 1))) {
            end--;
        }
        return s.substring(start, end);
    }
}
