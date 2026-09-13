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
 * <p><strong>This class only parses.</strong> It deliberately has no {@code verify} method any
 * more. The one it used to have was called from controllers like this:
 *
 * <pre>{@code
 * ETag.verify(ifMatch, branches.getById(id).version());   // transaction 1: read and compare
 * branches.update(id, command);                            // transaction 2: load again, write
 * }</pre>
 *
 * which reads as a guard and is not one. The comparison happened in a read-only transaction that
 * had already committed by the time the write began, so a change landing between the two was
 * invisible to it — and {@code @Version} could not catch it either, because the writing
 * transaction compared the row against the copy it had just loaded itself. Two administrators
 * editing one record inside that window both succeeded, and the later write silently discarded
 * the earlier one. The javadoc here claimed {@code @Version} "is what actually decides"; for that
 * path it decided nothing.
 *
 * <p>So the controller now parses the header and hands the number to the service, and the entity
 * checks it against itself inside the writing transaction — see
 * {@code AuditableEntity.requireVersion}. That comparison catches a change committed before the
 * load; Hibernate's {@code UPDATE ... WHERE version = ?} catches one committed after it. Both
 * answer {@code 412}.
 */
public final class ETag {

    private ETag() {
    }

    /** Formats a version as a strong entity tag. */
    public static String of(long version) {
        return "\"" + version + "\"";
    }

    /**
     * For an upsert endpoint, where the header is meaningless the first time — there is no version
     * to match against a resource that does not exist yet. Empty means absent; a client sending one
     * anyway for a row that turns out not to exist is harmless and is not enforced.
     *
     * @throws DomainException {@code 412} if present but unparseable
     */
    public static java.util.Optional<Long> optional(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(require(ifMatch));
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
}
