package com.oakebase.platform.internal.web;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.error.ErrorCode;
import com.oakebase.platform.api.error.Problem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestValueException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.Instant;
import java.util.ArrayList;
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

        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status);

        // Retry-After on a 429 is the difference between a client that waits the right amount and
        // one that guesses. AuthRateLimitFilter puts the caller's real remaining window here rather
        // than a constant, so a caller two seconds from reset does not wait a full minute.
        if (e.errorCode() == CommonError.RATE_LIMITED) {
            Object retryAfterSeconds = e.details().get("retryAfterSeconds");
            if (retryAfterSeconds != null) {
                builder = builder.header(HttpHeaders.RETRY_AFTER, retryAfterSeconds.toString());
            }
        }

        return builder.body(new ErrorResponse(e.errorCode().code(), e.getMessage(),
                CorrelationIdFilter.current(), Instant.now(), detailsOf(e.details())));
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
        // Field errors AND global ones. Reading only getFieldErrors() silently drops every
        // class-level constraint — a cross-field rule would answer 400 "0 invalid field(s)"
        // with nothing in details, which tells the caller neither what is wrong nor that
        // anything was checked.
        List<ErrorResponse.Detail> details = new ArrayList<>();
        e.getBindingResult().getFieldErrors().forEach(error ->
                details.add(new ErrorResponse.Detail(error.getField(), error.getDefaultMessage())));
        e.getBindingResult().getGlobalErrors().forEach(error ->
                details.add(new ErrorResponse.Detail(error.getObjectName(),
                        error.getDefaultMessage())));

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

    /*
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
        // The message stays server-side. IllegalArgumentException is thrown by our aggregates,
        // but also by Hibernate, Jackson and the JDK, and those messages carry table names, SQL
        // fragments and field values. Echoing it undoes the include-message: never that the error
        // contract sets precisely to stop that (spec §13.3). Reaching here at all means Bean
        // Validation should have caught it at the boundary — hence WARN, not DEBUG.
        log.warn("aggregate rejected input that validation should have caught: {}", e.toString());
        return respond(HttpStatus.BAD_REQUEST, CommonError.VALIDATION_FAILED,
                "the request was rejected; quote the correlation id when reporting it", List.of());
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

    /**
     * A statement waited past {@code lock_timeout} for a row another transaction held, or Postgres
     * broke a genuine deadlock by cancelling this transaction. Neither means the request itself was
     * wrong — the same request usually succeeds once the contention clears, unlike every other
     * exception in this file. Without this handler both fell through to the catch-all below as a
     * bare 500, indistinguishable from a real defect (module-auditor/definition-of-done-auditor,
     * third pass, live: a genuine Postgres deadlock between two concurrent multi-line {@code
     * SalesOrder} confirms, each locking two products' stock rows in the opposite order, surfaced
     * this way before the lock-ordering fix in {@code SalesOrderService.doConfirm} — this handler is
     * defense in depth for whatever contention shape that fix did not anticipate, not a replacement
     * for fixing lock ordering at the source). 503, not 409: the resource itself is not in conflict,
     * the database was just too busy to grant the lock in time.
     *
     * <p>Catches {@code PessimisticLockingFailureException} itself, not just its subclasses
     * {@code CannotAcquireLockException}/{@code DeadlockLoserDataAccessException} — module-auditor,
     * fifth pass. The reason first written here was wrong and was corrected during the sixth pass
     * (definition-of-done-auditor verified against Spring's own translator with {@code javap}): a
     * plain Postgres deadlock (SQLState {@code 40P01}) and a plain lock-wait timeout (SQLState
     * {@code 55P03}) both already mapped to one of the two subclasses on the plain-JDBC path, so
     * neither was actually falling through. What genuinely needed the parent class: the JPA path,
     * where Hibernate's own translator maps {@code org.hibernate.PessimisticLockException} straight
     * to the parent, and {@code CannotSerializeTransactionException} (a serialization failure, not a
     * lock wait, but the same "retry and it usually works" shape), neither of which the original
     * two-subclass list ever covered.
     */
    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<ErrorResponse> handleLockContention(PessimisticLockingFailureException e) {
        log.warn("lock contention or deadlock, retryable: {}", e.getMostSpecificCause().getMessage());
        return respond(HttpStatus.SERVICE_UNAVAILABLE, CommonError.CONCURRENT_CONTENTION,
                "another operation was using the same data; retry the request", List.of());
    }

    // ---------------------------------------------------------------- protocol
    //
    // Spring raises these before a controller is ever entered, and each already carries the
    // right status. Without handlers here they fall through to the Exception catch-all below and
    // become 500s — which is wrong three times over: the status misleads the client, a 500 tells
    // a well-behaved client to retry something that will never succeed, and every one of them
    // writes an ERROR line with a full stack trace. Since /api/v1/auth/** is permitAll, that made
    // `GET /api/v1/auth/login` an anonymous log-flood tool.

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMethod(HttpRequestMethodNotSupportedException e) {
        ResponseEntity<ErrorResponse> body = respond(HttpStatus.METHOD_NOT_ALLOWED,
                CommonError.METHOD_NOT_ALLOWED,
                "this endpoint does not accept " + e.getMethod(), List.of());

        // RFC 9110 makes Allow mandatory on a 405. getSupportedMethods() can be null when the
        // path matched nothing at all, so a plain setAll would NPE here.
        String[] allowed = e.getSupportedMethods();
        if (allowed == null || allowed.length == 0) {
            return body;
        }
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .header(HttpHeaders.ALLOW, String.join(", ", allowed))
                .body(body.getBody());
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMediaType(HttpMediaTypeNotSupportedException e) {
        return respond(HttpStatus.UNSUPPORTED_MEDIA_TYPE, CommonError.UNSUPPORTED_MEDIA_TYPE,
                "this endpoint reads application/json", List.of());
    }

    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<ErrorResponse> handleNotAcceptable(HttpMediaTypeNotAcceptableException e) {
        return respond(HttpStatus.NOT_ACCEPTABLE, CommonError.NOT_ACCEPTABLE,
                "this endpoint produces application/json", List.of());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse> handleNoEndpoint(NoResourceFoundException e) {
        return respond(HttpStatus.NOT_FOUND, CommonError.ENDPOINT_NOT_FOUND,
                "no endpoint answers that path", List.of());
    }

    // ---------------------------------------------------------------- fallback

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception e) {
        // Safety net for the framework exceptions not enumerated above. Anything implementing
        // ErrorResponse already knows its own status; if that status says the caller is at fault,
        // saying 500 instead would blame the wrong side and invite a pointless retry. Logged at
        // WARN because it is a request problem, not ours — but logged, because an unenumerated
        // one arriving here means this list wants another entry.
        if (e instanceof org.springframework.web.ErrorResponse framework
                && framework.getStatusCode().is4xxClientError()) {
            log.warn("unmapped client-side framework exception: {}", e.toString());
            return ResponseEntity.status(framework.getStatusCode())
                    .body(new ErrorResponse(CommonError.VALIDATION_FAILED.code(),
                            "the request was rejected", CorrelationIdFilter.current(),
                            Instant.now(), List.of()));
        }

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
            case METHOD_NOT_ALLOWED -> HttpStatus.METHOD_NOT_ALLOWED;
            case UNSUPPORTED_MEDIA_TYPE -> HttpStatus.UNSUPPORTED_MEDIA_TYPE;
            case NOT_ACCEPTABLE -> HttpStatus.NOT_ACCEPTABLE;
            case RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
            case INTERNAL -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
    }

}
