package com.oakebase.platform.api.web;

import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.error.CommonError;

/**
 * Optimistic locking over HTTP, using the mechanism HTTP already has.
 *
 * <p>{@code GET} returns {@code ETag: "3"}; {@code PUT} must send {@code If-Match: "3"}. A stale
 * value is {@code 412}, a missing one {@code 428}. Putting the version in the request body would
 * work too, but it is a private convention every client has to be told about, and it cannot be
 * enforced by a proxy or a cache.
 *
 * <p>The check here is a fast precondition, not the real guard. Two requests can both pass it and
 * race; {@code @Version} on the entity is what actually decides, raising an optimistic lock
 * failure that the handler maps to the same {@code 412}. This exists so the common case fails
 * early with a clear reason instead of after a wasted transaction.
 */
public final class ETag {

    private ETag() {
    }

    /** Formats a version as a strong entity tag. */
    public static String of(long version) {
        return "\"" + version + "\"";
    }

    /**
     * @throws DomainException {@code 428} if absent, {@code 412} if unparseable
     */
    public static long require(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new DomainException(CommonError.PRECONDITION_REQUIRED,
                    "If-Match header is required; GET the resource first and send back its ETag");
        }

        String value = ifMatch.trim();
        if (value.startsWith("W/")) {
            value = value.substring(2);   // weak validators are accepted, not distinguished
        }
        value = value.replace("\"", "").trim();

        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new DomainException(CommonError.VERSION_CONFLICT,
                    "If-Match is not a valid entity tag: " + ifMatch);
        }
    }

    /** @throws DomainException {@code 412} if the caller is editing a version that has moved on */
    public static void verify(String ifMatch, long currentVersion) {
        long expected = require(ifMatch);
        if (expected != currentVersion) {
            throw new DomainException(CommonError.VERSION_CONFLICT,
                    "the resource has changed since version " + expected
                            + "; reload it and retry");
        }
    }
}
