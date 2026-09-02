package com.oakebase.platform.api.error;

/**
 * What kind of failure this is, in domain terms.
 *
 * <p>Deliberately not an HTTP status. A domain rule does not know it is being invoked over HTTP —
 * the same service is called by scheduled jobs and event handlers, where a 409 is meaningless.
 * The web layer owns the translation, in exactly one place.
 */
public enum Problem {

    /** Input is malformed or fails a field constraint. */
    VALIDATION,

    /** The target does not exist, or is outside the caller's scope — the two are indistinguishable
     *  on purpose, because saying "exists but forbidden" leaks the existence. */
    NOT_FOUND,

    /** A business rule forbids this in the current state: duplicate code, still has children. */
    CONFLICT,

    /** Well-formed and permitted, but not processable now — posting into a closed period. */
    UNPROCESSABLE,

    /** The caller lacks the permission, or the scope. */
    FORBIDDEN,

    /** Someone else changed the row first. */
    CONCURRENCY,

    /** The caller must state which version it is editing, and did not. */
    PRECONDITION_REQUIRED,

    /** No caller at all: absent, malformed or expired credentials. */
    UNAUTHENTICATED,

    /** Too many attempts, too quickly. The caller should back off and retry later. */
    /**
     * The request did not use this endpoint's HTTP contract: wrong method, a body in a media type
     * the endpoint does not read, or a demand for a representation it cannot produce.
     *
     * <p>Domain code never raises these — they are settled before a controller is entered — but
     * they still have to reach the client as the documented error shape rather than as a bare
     * status, because a client that branches on {@code code} finds nothing to branch on otherwise.
     */
    METHOD_NOT_ALLOWED,

    UNSUPPORTED_MEDIA_TYPE,

    NOT_ACCEPTABLE,

    RATE_LIMITED,

    /** Not a business outcome — a defect. The only one the client is told nothing about. */
    INTERNAL
}
