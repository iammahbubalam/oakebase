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
    RATE_LIMITED,

    /** Not a business outcome — a defect. The only one the client is told nothing about. */
    INTERNAL
}
