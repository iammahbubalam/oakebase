package com.oakebase.platform.internal.security;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;

/**
 * Refuses authentication attempts from an address that is making too many.
 *
 * <p>A filter, not a check inside the service, for one reason: it has to run <strong>before</strong>
 * the password is hashed. The whole cost being defended against is the BCrypt work, so a limit
 * applied after it would be a limit on nothing.
 *
 * <p>Only {@code /api/v1/auth/**}. Everything else already requires a valid token, so the cheapest
 * way to reach expensive work there is to hold a credential — and an authenticated caller who
 * misbehaves is an account to disable, not an address to throttle.
 */
@Component
public class AuthRateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(AuthRateLimitFilter.class);

    private final AuthRateLimiter limiter;
    private final HandlerExceptionResolver exceptionResolver;

    AuthRateLimitFilter(AuthRateLimiter limiter,
                        @Qualifier("handlerExceptionResolver")
                        HandlerExceptionResolver exceptionResolver) {
        this.limiter = limiter;
        this.exceptionResolver = exceptionResolver;
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/v1/auth/");
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain)
            throws ServletException, IOException {

        if (!limiter.tryAcquire(clientKey(request))) {
            log.warn("rate limit exceeded for {} on {}", clientKey(request),
                    request.getRequestURI());

            // Handed to the resolver, not thrown.
            //
            // A filter runs outside DispatcherServlet, so an exception thrown here never reaches
            // @RestControllerAdvice — the servlet container turns it into its own 500, and a
            // throttled caller would be told the server is broken instead of being told to slow
            // down. Resolving explicitly routes it through the same advice every other error uses,
            // so a 429 has the identical shape.
            exceptionResolver.resolveException(request, response, null,
                    new DomainException(CommonError.RATE_LIMITED,
                            "Too many attempts. Wait a minute and try again."));
            return;
        }
        chain.doFilter(request, response);
    }

    /**
     * The socket address, never {@code X-Forwarded-For}.
     *
     * <p>A forwarded header is caller-supplied unless a trusted proxy overwrites it, so honouring
     * it here would let an attacker reset their own limit by changing one header — turning the
     * defence into a formality. Behind a real proxy this needs {@code ForwardedHeaderFilter} and a
     * configured trusted-proxy list, and until that exists the socket address is the honest answer.
     */
    private static String clientKey(HttpServletRequest request) {
        String address = request.getRemoteAddr();
        return address == null ? "unknown" : address;
    }
}
