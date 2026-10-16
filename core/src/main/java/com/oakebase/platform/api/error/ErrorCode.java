package com.oakebase.platform.api.error;

/**
 * A stable, machine-readable failure identifier: {@code MODULE.CONDITION}.
 *
 * <p>Part of the API contract. Once published a code never changes meaning — clients branch on it,
 * and silently repurposing one breaks them with no error visible anywhere.
 *
 * <p>Each module implements this with a single enum. That is what keeps the design flat as the
 * system grows: adding a failure is one enum constant, adding a module is one enum file, and the
 * exception handler never changes because it maps <em>families</em> of exception rather than
 * individual errors.
 *
 * <p>Two tests enforce the parts a convention cannot: codes are globally unique and correctly
 * prefixed, and {@code DomainException} is the only throwable in the codebase.
 */
public interface ErrorCode {

    /** For example {@code LOCATION.CODE_TAKEN}. Must be {@code MODULE.CONDITION}, upper case. */
    String code();

    /** The semantic category. The web layer alone turns this into a status. */
    Problem problem();

    /**
     * One sentence, written for whoever integrates against this API — not for the developer who
     * threw it. Published in {@code docs/api/error-catalog.md}, which is generated from these,
     * so documentation cannot drift from the code.
     */
    String description();

    /** The part before the dot. Used by the uniqueness test to check a code sits in its module. */
    default String module() {
        String value = code();
        int dot = value.indexOf('.');
        return dot < 0 ? value : value.substring(0, dot);
    }
}
