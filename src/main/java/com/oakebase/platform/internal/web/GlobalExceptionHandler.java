package com.oakebase.platform.internal.web;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.error.ErrorCode;
import com.oakebase.platform.api.error.Problem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestValueException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * The single place where a failure becomes an HTTP response.
 *
 * <p>Domain code throws {@link DomainException} carrying a {@link Problem}; the mapping from
 * problem to status lives here and nowhere else. That is what keeps services callable from
 * scheduled jobs and event handlers, where a status code would be meaningless.
 *
 * <p>Anything unrecognised becomes a 500 with a generic message and is logged in full server-side.
 * The client gets the correlation id and nothing more — an exception message can carry a table
 * name, a SQL fragment or a value it should never see.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // ---------------------------------------------------------------- domain

    @ExceptionHandler(DomainException.class)
    public ResponseEntity<ErrorResponse> handleDomain(DomainException e) {
        HttpStatus status = statusFor(e.problem());

        // Expected outcomes, not incidents: logged at debug so a client hammering a duplicate
        // code does not drown the logs a real failure would appear in.
        log.debug("{} -> {}: {}", e.errorCode().code(), status.value(), e.getMessage());

        return respond(status, e.errorCode(), e.getMessage(), detailsOf(e.details()));
    }

    private static List<ErrorResponse.Detail> detailsOf(Map<String, Object> details) {
        return details.entrySet().stream()
                .map(entry -> new ErrorResponse.Detail(
                        entry.getKey(),
                        entry.getValue() == null ? null : entry.getValue().toString()))
                .toList();
    }

    // ---------------------------------------------------------------- request shape

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException e) {
        List<ErrorResponse.Detail> details = e.getBindingResult().getFieldErrors().stream()
                .map(error -> new ErrorResponse.Detail(error.getField(), error.getDefaultMessage()))
                .toList();

        return respond(HttpStatus.BAD_REQUEST, CommonError.VALIDATION_FAILED,
                "the request has " + details.size() + " invalid field(s)", details);
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class,
            MissingRequestValueException.class
    })
    public ResponseEntity<ErrorResponse> handleMalformed(Exception e) {
        return respond(HttpStatus.BAD_REQUEST, CommonError.VALIDATION_FAILED,
                "the request could not be read", List.of());
    }

    /**
     * Thrown by an aggregate rejecting a value the web layer should have caught — a blank name, a
     * null reference. A 400 is right for the caller, but it also means validation is missing one
     * layer up, so it is logged at warn.
     */
    /**
     * An aggregate refusing input that bean validation did not catch.
     *
     * <p>The message is passed through because these are written for whoever sent the request —
     * "username must be 3-50 characters of a-z, 0-9, '.', '_' or '-'" is exactly what the caller
     * needs. That is only safe because the throw sites are aggregate guards, never arbitrary
     * failures; see {@link #handleNullPointer} for why the sibling case cannot share this.
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> handleIllegalArgument(IllegalArgumentException e) {
        log.warn("aggregate rejected input that validation should have caught: {}", e.toString());
        return respond(HttpStatus.BAD_REQUEST, CommonError.VALIDATION_FAILED,
                e.getMessage() == null ? "invalid request" : e.getMessage(), List.of());
    }

    /**
     * A {@link NullPointerException} is a defect in this system, not bad input.
     *
     * <p>It used to share the handler above, which was wrong twice over. It answered <strong>400
     * </strong>, telling the caller they had made a mistake when the mistake was ours and no change
     * to their request could fix it — and it logged at WARN, so a genuine bug arrived looking like
     * routine validation noise. It also echoed {@code e.getMessage()}, and a helpful-NPE message
     * reads {@code Cannot invoke "String.length()" because "<local3>" is null}: internal structure,
     * handed to the caller, undoing the {@code include-message: never} the error contract sets
     * precisely to prevent that (spec §13.3).
     */
    @ExceptionHandler(NullPointerException.class)
    public ResponseEntity<ErrorResponse> handleNullPointer(NullPointerException e) {
        log.error("null dereference — this is a defect, not a bad request", e);
        return respond(HttpStatus.INTERNAL_SERVER_ERROR, CommonError.UNEXPECTED,
                "an unexpected error occurred", List.of());
    }

    // ---------------------------------------------------------------- persistence

    /**
     * The real optimistic lock failure, as opposed to the {@code If-Match} precondition. Two
     * requests can both pass the header check and race; {@code @Version} decides, and the loser
     * arrives here. Same status, so the client cannot tell which guard fired — and does not care.
     */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ErrorResponse> handleOptimisticLock(OptimisticLockingFailureException e) {
        return respond(HttpStatus.PRECONDITION_FAILED, CommonError.VERSION_CONFLICT,
                "the resource was changed by someone else; reload it and retry", List.of());
    }

    /**
     * A constraint the application did not check first. Every one of these is a missing service
     * check — logged at warn with the constraint name, but never echoed to the client, because
     * the message carries table and column names.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handleIntegrity(DataIntegrityViolationException e) {
        log.warn("database constraint rejected a write the service allowed: {}",
                e.getMostSpecificCause().getMessage());
        return respond(HttpStatus.CONFLICT, CommonError.VALIDATION_FAILED,
                "the request conflicts with existing data", List.of());
    }

    // ---------------------------------------------------------------- fallback

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception e) {
        // Full detail server-side, nothing but the correlation id to the client.
        log.error("unhandled exception", e);
        return respond(HttpStatus.INTERNAL_SERVER_ERROR, CommonError.UNEXPECTED,
                "an unexpected error occurred; quote the correlation id when reporting it",
                List.of());
    }

    // ---------------------------------------------------------------- plumbing

    private static ResponseEntity<ErrorResponse> respond(HttpStatus status, ErrorCode code,
                                                         String message,
                                                         List<ErrorResponse.Detail> details) {
        return ResponseEntity.status(status).body(new ErrorResponse(
                code.code(), message, CorrelationIdFilter.current(), Instant.now(), details));
    }

    private static HttpStatus statusFor(Problem problem) {
        return switch (problem) {
            case VALIDATION -> HttpStatus.BAD_REQUEST;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            // Out-of-scope entities return 404, not 403: a 403 confirms the record exists.
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case UNPROCESSABLE -> HttpStatus.UNPROCESSABLE_CONTENT;
            case CONCURRENCY -> HttpStatus.PRECONDITION_FAILED;
            case PRECONDITION_REQUIRED -> HttpStatus.PRECONDITION_REQUIRED;
            case UNAUTHENTICATED -> HttpStatus.UNAUTHORIZED;
            case RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
            case INTERNAL -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
    }

}
