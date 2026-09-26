package com.oakebase.platform.api.web;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

/**
 * Opaque keyset cursors (core plan 18). A cursor carries the endpoint's own tag plus the sort keys
 * of the last row returned, base64url-encoded — so it cannot be replayed against another list, and
 * a client has no reason to build one by hand. Not a secret and not signed: a forged cursor only
 * moves the caller's own starting point within data it is already allowed to read, because every
 * list query still applies the caller's scope.
 *
 * <p>Also owns the page-size rule every list shares: default 50, capped at 200.
 */
public final class Cursor {

    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 200;
    private static final String SEPARATOR = "\u001f"; // unit separator — cannot appear in a code

    private Cursor() {
    }

    /** {@code limit} clamped to 1..200; zero or negative means the default. */
    public static int limit(int requested) {
        return requested <= 0 ? DEFAULT_LIMIT : Math.min(requested, MAX_LIMIT);
    }

    public static String encode(String tag, Object... keys) {
        StringBuilder raw = new StringBuilder(tag);
        for (Object key : keys) {
            raw.append(SEPARATOR).append(key == null ? "" : key.toString());
        }
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.toString().getBytes(StandardCharsets.UTF_8));
    }

    /**
     * The sort keys a cursor carries, or {@code null} for no cursor (first page).
     *
     * @throws DomainException {@code COMMON.INVALID_CURSOR} (400) if it does not decode, was issued
     *                         by a different list, or carries the wrong number of keys
     */
    public static List<String> decode(String cursor, String tag, int keyCount) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        String raw;
        try {
            raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
        String[] parts = raw.split(SEPARATOR, -1);
        if (parts.length != keyCount + 1 || !parts[0].equals(tag)) {
            throw invalid();
        }
        return List.of(parts).subList(1, parts.length);
    }

    /** A decoded key as a UUID; a malformed one is {@code INVALID_CURSOR}, not a 500. */
    public static java.util.UUID uuid(String key) {
        try {
            return java.util.UUID.fromString(key);
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
    }

    /** A decoded key as an {@link java.time.Instant}; a malformed one is {@code INVALID_CURSOR}. */
    public static java.time.Instant instant(String key) {
        try {
            return java.time.Instant.parse(key);
        } catch (java.time.format.DateTimeParseException e) {
            throw invalid();
        }
    }

    /**
     * A decoded key through a value type's own parser (e.g. {@code Code::of},
     * {@code LocalDate::parse}); a parser that refuses it — {@link IllegalArgumentException} or
     * {@link java.time.DateTimeException} — means {@code INVALID_CURSOR}.
     */
    public static <T> T key(String key, java.util.function.Function<String, T> parse) {
        try {
            return parse.apply(key);
        } catch (IllegalArgumentException | java.time.DateTimeException e) {
            throw invalid();
        }
    }

    private static DomainException invalid() {
        return new DomainException(CommonError.INVALID_CURSOR, "invalid cursor");
    }
}
