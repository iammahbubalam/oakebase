package com.oakebase.platform.api.web;

import org.jspecify.annotations.Nullable;
import java.util.List;
import java.util.function.Function;

/**
 * The one list shape every list endpoint returns (core plan 18, spec §13.1):
 * {@code { "items": [...], "nextCursor": "..." | null }}. {@code nextCursor} is opaque — a client
 * passes it back as {@code ?cursor=} verbatim and never builds or parses it.
 */
public record CursorPage<T>(List<T> items, @Nullable String nextCursor) {

    public static <T> CursorPage<T> empty() {
        return new CursorPage<>(List.of(), null);
    }

    /** The same page with each item mapped — for a service that returns entities to its controller. */
    public <R> CursorPage<R> map(Function<T, R> mapper) {
        return new CursorPage<>(items.stream().map(mapper).toList(), nextCursor);
    }

    /**
     * Builds a page from a keyset query that fetched {@code limit + 1} rows: the extra row only
     * proves there is a next page and is dropped. {@code cursorOf} encodes the last kept row's sort
     * keys — see {@link Cursor#encode}.
     */
    public static <R, T> CursorPage<T> of(List<R> fetched, int limit, Function<R, T> toItem,
                                           Function<R, String> cursorOf) {
        boolean more = fetched.size() > limit;
        List<R> kept = more ? fetched.subList(0, limit) : fetched;
        String next = more ? cursorOf.apply(kept.get(kept.size() - 1)) : null;
        return new CursorPage<>(kept.stream().map(toItem).toList(), next);
    }
}
