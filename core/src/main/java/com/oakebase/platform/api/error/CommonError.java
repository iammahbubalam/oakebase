package com.oakebase.platform.api.error;

/**
 * Failures that belong to no single module.
 *
 * <p>Master-data lifecycle rules live here because they are enforced by {@code LifecycleEntity},
 * which cannot know which module it is serving. The message names the offending thing
 * ("location DHK is archived"), so a shared code loses nothing a caller needs.
 */
public enum CommonError implements ErrorCode {

    ARCHIVED("COMMON.ARCHIVED", Problem.CONFLICT,
            "The record is archived and cannot be modified. Reactivate it first."),

    ALREADY_ARCHIVED("COMMON.ALREADY_ARCHIVED", Problem.CONFLICT,
            "The record is already archived."),

    ALREADY_ACTIVE("COMMON.ALREADY_ACTIVE", Problem.CONFLICT,
            "The record is already active."),

    DATE_TOO_FAR_AHEAD("COMMON.DATE_TOO_FAR_AHEAD", Problem.UNPROCESSABLE,
            "The date is further in the future than this system accepts for a posting (24 hours by default). "
                    + "Check the date; a typo in the year is the usual cause."),

    DATE_TOO_FAR_BACK("COMMON.DATE_TOO_FAR_BACK", Problem.UNPROCESSABLE,
            "The date is older than the posting window this deployment allows. Ask an administrator, or use a date inside the window. "
                    + "(Opening balances are exempt.)"),

    VERSION_CONFLICT("COMMON.VERSION_CONFLICT", Problem.CONCURRENCY,
            "The record changed since you loaded it. Fetch it again and reapply your change."),

    PRECONDITION_REQUIRED("COMMON.PRECONDITION_REQUIRED", Problem.PRECONDITION_REQUIRED,
            "This endpoint requires an If-Match header carrying the ETag from a prior GET."),

    IDEMPOTENCY_KEY_REQUIRED("COMMON.IDEMPOTENCY_KEY_REQUIRED", Problem.PRECONDITION_REQUIRED,
            "This endpoint requires an Idempotency-Key header. Generate one per distinct attempt "
                    + "and send the same value again if you retry."),

    IDEMPOTENCY_KEY_CONFLICT("COMMON.IDEMPOTENCY_KEY_CONFLICT", Problem.CONFLICT,
            "This Idempotency-Key was already used with a different request, or is still being "
                    + "processed. Send a new key, or wait and retry with the same one."),

    VALIDATION_FAILED("COMMON.VALIDATION_FAILED", Problem.VALIDATION,
            "The request was rejected. See details for the fields at fault."),
    INVALID_CURSOR("COMMON.INVALID_CURSOR", Problem.VALIDATION,
            "The cursor is not one this list issued. Pass back the nextCursor from the previous "
                    + "page exactly as received, or omit it to start from the first page."),

    UNAUTHENTICATED("COMMON.UNAUTHENTICATED", Problem.UNAUTHENTICATED,
            "Authentication is required. Sign in, or refresh an expired access token."),

    FORBIDDEN("COMMON.FORBIDDEN", Problem.FORBIDDEN,
            "You do not hold this permission within the scope of the record you are acting on."),

    ENDPOINT_NOT_FOUND("COMMON.ENDPOINT_NOT_FOUND", Problem.NOT_FOUND,
            "No endpoint answers that path. Check the method and the spelling; this is not a "
                    + "statement about whether any particular record exists."),

    METHOD_NOT_ALLOWED("COMMON.METHOD_NOT_ALLOWED", Problem.METHOD_NOT_ALLOWED,
            "That HTTP method is not accepted here. The Allow header lists the ones that are; "
                    + "state transitions are POST to a named sub-resource, never PATCH of a status field."),

    UNSUPPORTED_MEDIA_TYPE("COMMON.UNSUPPORTED_MEDIA_TYPE", Problem.UNSUPPORTED_MEDIA_TYPE,
            "The request body was not in a media type this endpoint reads. Send application/json "
                    + "and set the Content-Type header to match."),

    NOT_ACCEPTABLE("COMMON.NOT_ACCEPTABLE", Problem.NOT_ACCEPTABLE,
            "This endpoint cannot produce any of the media types the Accept header asked for. "
                    + "It answers application/json."),

    RATE_LIMITED("COMMON.RATE_LIMITED", Problem.RATE_LIMITED,
            "Too many attempts from this address. Wait and try again; the limit exists so that guessing passwords is slow and so that one caller cannot exhaust the server."),

    CONCURRENT_CONTENTION("COMMON.CONCURRENT_CONTENTION", Problem.CONCURRENCY,
            "The database could not complete this within its lock wait budget, because another "
                    + "operation was using the same rows, or a deadlock was detected and this "
                    + "transaction was cancelled to resolve it. Retry the request."),

    // ------------------------------------------------------------ settings (core plan 42)

    SETTING_NOT_FOUND("COMMON.SETTING_NOT_FOUND", Problem.NOT_FOUND,
            "No such setting here: the key is unknown, the place does not exist or belongs to another organization, "
                    + "or you may not see it. Deliberately one answer for all of them, so nothing can be probed."),

    SETTING_VALUE_INVALID("COMMON.SETTING_VALUE_INVALID", Problem.VALIDATION,
            "The value does not fit the setting: wrong type, out of range, or not one of the allowed values. The message names the rule."),

    SETTING_SCOPE_NOT_ALLOWED("COMMON.SETTING_SCOPE_NOT_ALLOWED", Problem.UNPROCESSABLE,
            "This setting cannot be set at that kind of place. The settings list shows where each setting may be set."),

    UNEXPECTED("COMMON.UNEXPECTED", Problem.INTERNAL,
            "An unexpected failure. Quote the correlationId when reporting it.");

    private final String code;
    private final Problem problem;
    private final String description;

    CommonError(String code, Problem problem, String description) {
        this.code = code;
        this.problem = problem;
        this.description = description;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public Problem problem() {
        return problem;
    }

    @Override
    public String description() {
        return description;
    }
}
