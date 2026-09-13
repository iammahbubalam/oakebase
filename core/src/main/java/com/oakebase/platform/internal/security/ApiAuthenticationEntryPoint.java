package com.oakebase.platform.internal.security;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.ErrorCode;
import com.oakebase.platform.internal.web.CorrelationIdFilter;
import com.oakebase.platform.internal.web.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

/**
 * The error contract, applied to the two rejections Spring Security issues itself.
 *
 * <p>These are the only failures that never reach {@code GlobalExceptionHandler}: the security
 * filter chain rejects before the {@code DispatcherServlet} is entered, so the
 * {@code @RestControllerAdvice} below it is never consulted. The previous
 * {@code HttpStatusEntryPoint} therefore answered a bare <strong>401 with an empty body</strong> —
 * no {@code code}, no {@code correlationId}, nothing for a client that branches on the error shape
 * every other endpoint returns, and nothing to quote when reporting the failure.
 *
 * <p>The body is written by hand rather than through a converter because there is no handler and
 * no content negotiation at this point in the chain; {@code application/json} is the only thing
 * this API produces, so there is nothing to negotiate.
 */
@Component
class ApiAuthenticationEntryPoint implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final ObjectMapper json;

    ApiAuthenticationEntryPoint(ObjectMapper json) {
        this.json = json;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {

        // WWW-Authenticate is what makes this a well-formed 401 rather than a 403 wearing the
        // wrong number: RFC 9110 requires the challenge, and it is how a client tells "you sent
        // no credential" from "your credential was refused".
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer realm=\"oakebase\"");
        write(response, HttpStatus.UNAUTHORIZED, CommonError.UNAUTHENTICATED,
                "Authentication is required. Send a bearer token, or refresh an expired one.");
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException deniedException) throws IOException {

        write(response, HttpStatus.FORBIDDEN, CommonError.FORBIDDEN,
                "You do not hold this permission in this scope.");
    }

    private void write(HttpServletResponse response, HttpStatus status, ErrorCode code,
                       String message) throws IOException {

        if (response.isCommitted()) {
            return;
        }
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        // A credential failure must never be cached, least of all by a shared proxy.
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");

        json.writeValue(response.getOutputStream(), new ErrorResponse(
                code.code(), message, CorrelationIdFilter.current(), Instant.now(), List.of()));
    }
}
