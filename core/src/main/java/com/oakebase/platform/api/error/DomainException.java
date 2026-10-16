package com.oakebase.platform.api.error;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The single exception type for anything a caller can provoke.
 *
 * <p>One hierarchy, not one class per failure. A previous iteration of this codebase accumulated
 * duplicate exception types because there was no taxonomy, and the handler ended up guessing at
 * status codes from class names.
 *
 * <p>Carries no HTTP knowledge — see {@link Problem}. It carries a code, a human message, and
 * optional {@code details} for whatever the client needs in order to act: the conflicting code,
 * the id that was not found, the version that was stale.
 *
 * <p>Unchecked on purpose. These are business outcomes, not recoverable I/O failures; a caller
 * that cannot handle one should let it reach the handler rather than be forced to declare it.
 */
public class DomainException extends RuntimeException {

    /**
     * Fixed rather than generated. This is never actually serialised — it does not cross a
     * process boundary — but leaving it out makes javac warn on every build, and a build with
     * standing warnings is one where a new warning goes unnoticed.
     */
    private static final long serialVersionUID = 1L;

    private final transient ErrorCode errorCode;
    private final transient Map<String, Object> details;

    public DomainException(ErrorCode errorCode, String message) {
        this(errorCode, message, Map.of());
    }

    public DomainException(ErrorCode errorCode, String message, Map<String, Object> details) {
        super(message);
        this.errorCode = Objects.requireNonNull(errorCode, "errorCode");
        this.details = details == null ? Map.of() : Map.copyOf(details);
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    public Problem problem() {
        return errorCode.problem();
    }

    public Map<String, Object> details() {
        return details;
    }

    // ---------------------------------------------------------------- builders
    //
    // Read at the throw site as the sentence they represent:
    //     throw notFound(LOCATION_NOT_FOUND, "location", id);

    public static DomainException notFound(ErrorCode code, String what, Object id) {
        return new DomainException(code, what + " " + id + " does not exist",
                details("id", id));
    }

    public static DomainException conflict(ErrorCode code, String message) {
        return new DomainException(code, message);
    }

    public static DomainException conflict(ErrorCode code, String message,
                                           Map<String, Object> details) {
        return new DomainException(code, message, details);
    }

    private static Map<String, Object> details(String key, Object value) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put(key, value == null ? null : value.toString());
        return map;
    }
}
