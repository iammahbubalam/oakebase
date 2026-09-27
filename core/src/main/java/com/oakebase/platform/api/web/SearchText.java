package com.oakebase.platform.api.web;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import org.jspecify.annotations.Nullable;

import java.util.Locale;
import java.util.Map;

/**
 * The one rule for a list's {@code ?q=} (core plan 19c): code <em>starts with</em> it, or name
 * <em>contains</em> it, both case-insensitive. This class turns the raw parameter into the two
 * {@code LIKE} patterns; each module's query applies them with {@code ESCAPE '\'} so a {@code %},
 * {@code _} or {@code \} someone types matches itself, not as a wildcard.
 */
public final class SearchText {

    public static final int MAX_LENGTH = 100;

    private SearchText() {
    }

    /**
     * The search term, trimmed and lower-cased, or {@code null} for "no filter" (absent or blank).
     *
     * @throws DomainException {@code COMMON.VALIDATION_FAILED} if longer than {@value #MAX_LENGTH}
     */
    public static @Nullable String normalize(@Nullable String q) {
        if (q == null || q.isBlank()) {
            return null;
        }
        String trimmed = q.strip();
        if (trimmed.length() > MAX_LENGTH) {
            throw new DomainException(CommonError.VALIDATION_FAILED,
                    "search text is longer than " + MAX_LENGTH + " characters",
                    Map.<String, Object>of("q", "size must be at most " + MAX_LENGTH));
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    /** {@code <term>%} — for "code starts with". */
    public static String prefix(String normalized) {
        return escape(normalized) + "%";
    }

    /** {@code %<term>%} — for "name contains". */
    public static String contains(String normalized) {
        return "%" + escape(normalized) + "%";
    }

    private static String escape(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
