package com.oakebase.platform.internal.web;

import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * No database, no Spring context — {@code handleLockContention} is a pure mapping from exception
 * type to response, the same tier as a domain rules test. Proves what round 5/6 changed and no
 * prior test named: the handler catches the shared parent {@link PessimisticLockingFailureException}
 * directly, not just the two subclasses ({@link CannotAcquireLockException},
 * {@code DeadlockLoserDataAccessException}) it used to be scoped to — module-auditor/definition-of-
 * done-auditor, fifth and sixth passes, both mutation-tested this undetected before this test
 * existed (narrowing the handler back to the two subclasses left every other test green).
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void mapsTheParentTypeDirectlyToServiceUnavailable() {
        // Constructed as the parent type itself, not a subclass — this is exactly the case a
        // handler scoped only to CannotAcquireLockException/DeadlockLoserDataAccessException would
        // miss, falling through to the generic 500 handler instead.
        PessimisticLockingFailureException e = new PessimisticLockingFailureException("lock timeout");

        ResponseEntity<ErrorResponse> response = handler.handleLockContention(e);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("COMMON.CONCURRENT_CONTENTION");
    }

    @Test
    void stillMapsTheSubclassesTheOriginalHandlerWasScopedTo() {
        ResponseEntity<ErrorResponse> response =
                handler.handleLockContention(new CannotAcquireLockException("lock timeout"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("COMMON.CONCURRENT_CONTENTION");
    }

    /**
     * The two tests above call {@code handleLockContention} as a plain Java method — they prove the
     * method body's own mapping is correct, but not that Spring's dispatcher would ever actually
     * route a raised exception to it; that routing is governed entirely by the
     * {@code @ExceptionHandler} annotation's declared value, which nothing else here exercises.
     * Reflecting on it directly closes exactly that gap: the one thing that would silently break the
     * live behavior without changing this method's own logic at all is someone narrowing the
     * annotation's declared type back to the two subclasses.
     */
    @Test
    void theAnnotationItselfDeclaresTheParentType() throws NoSuchMethodException {
        Method method = GlobalExceptionHandler.class.getMethod(
                "handleLockContention", PessimisticLockingFailureException.class);
        ExceptionHandler annotation = method.getAnnotation(ExceptionHandler.class);
        assertThat(annotation.value()).containsExactly(PessimisticLockingFailureException.class);
    }
}
