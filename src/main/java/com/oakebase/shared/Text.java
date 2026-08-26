package com.oakebase.shared;

/**
 * Normalisation every aggregate needs on the way in.
 *
 * <p>Exists so that "blank means absent" is decided once. When each entity trims its own strings,
 * one of them eventually forgets and the database ends up holding {@code ""} and {@code null} for
 * the same idea — and every query then needs to handle both.
 */
public final class Text {

    private Text() {
    }

    /** @throws IllegalArgumentException if null or blank */
    public static String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }

    /** Blank becomes {@code null}, so absent has exactly one representation. */
    public static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** @throws IllegalArgumentException if longer than {@code max} */
    public static String atMost(String value, int max, String field) {
        if (value != null && value.length() > max) {
            throw new IllegalArgumentException(
                    field + " must be at most " + max + " characters, was " + value.length());
        }
        return value;
    }
}
