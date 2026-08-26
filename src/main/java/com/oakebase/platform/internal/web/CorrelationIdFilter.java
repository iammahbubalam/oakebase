package com.oakebase.platform.internal.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Gives every request an id, and puts it where everything else can find it.
 *
 * <p>One value ties together the access log, the application logs, the error response and later
 * the audit log and outbox rows. Without it, diagnosing a report of "it failed around 3pm" means
 * reading every line logged around 3pm.
 *
 * <p>Accepts an inbound {@code X-Correlation-Id} so a caller's id survives into this system, and
 * echoes it back on the response so the caller can quote it.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Correlation-Id";
    public static final String MDC_KEY = "correlationId";

    private static final int MAX_LENGTH = 64;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String correlationId = sanitise(request.getHeader(HEADER));
        MDC.put(MDC_KEY, correlationId);
        response.setHeader(HEADER, correlationId);
        try {
            chain.doFilter(request, response);
        } finally {
            // Cleared in a finally block, always. A thread returned to the pool carrying a stale
            // value attributes the next request's logs to the previous caller.
            MDC.remove(MDC_KEY);
        }
    }

    /**
     * An inbound value is untrusted input that ends up in log lines. Anything outside a safe
     * alphabet is replaced rather than trusted, so a caller cannot inject newlines and forge
     * log entries.
     */
    private static String sanitise(String inbound) {
        if (inbound == null || inbound.isBlank()) {
            return UUID.randomUUID().toString();
        }
        String trimmed = inbound.trim();
        if (trimmed.length() > MAX_LENGTH || !trimmed.matches("[A-Za-z0-9._:-]+")) {
            return UUID.randomUUID().toString();
        }
        return trimmed;
    }

    /** The current request's id, for anything that needs to record it. */
    public static String current() {
        String value = MDC.get(MDC_KEY);
        return value == null ? "none" : value;
    }
}
