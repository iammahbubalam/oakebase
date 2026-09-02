package com.oakebase.platform.internal.security;

import com.oakebase.platform.api.security.AuthenticatedPrincipal;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.PrincipalResolver;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.jspecify.annotations.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Turns a bearer token into an authenticated caller.
 *
 * <p>Two steps, and the second is the one that matters. The token is verified — signature, expiry,
 * issuer, type — and then its subject is <strong>resolved against the database</strong>. A valid
 * signature proves only that this system issued the token; it says nothing about whether the
 * account still exists, is still enabled, or still holds anything. That is why a dismissed
 * employee loses access on their next request rather than when their token expires.
 *
 * <p>Dispatch by realm is what lets {@code ecom} be added later without touching this class: the
 * token carries which population its subject belongs to, and each module registers a
 * {@link PrincipalResolver} for its own. This filter never learns that customers exist.
 *
 * <p><strong>A bad token is not an error here.</strong> The chain continues unauthenticated, and
 * the authorization rules decide what that means — 401 for a protected endpoint, and nothing at
 * all for a public one. Rejecting outright would make {@code /auth/login} unreachable to anyone
 * holding an expired token, which is precisely the person who needs it.
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    private static final String BEARER = "Bearer ";

    private final TokenIssuer tokens;
    private final Map<PrincipalType, PrincipalResolver> resolvers =
            new EnumMap<>(PrincipalType.class);

    JwtAuthenticationFilter(TokenIssuer tokens, List<PrincipalResolver> providers) {
        this.tokens = tokens;
        for (PrincipalResolver provider : providers) {
            PrincipalResolver clash = resolvers.put(provider.type(), provider);
            if (clash != null) {
                // Two resolvers for one realm means bean ordering decides who a caller is.
                throw new IllegalStateException(
                        "two PrincipalResolvers claim " + provider.type() + ": "
                                + clash.getClass().getName() + " and "
                                + provider.getClass().getName());
            }
        }
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain)
            throws ServletException, IOException {

        // Never overwrite an authentication another filter established.
        if (SecurityContextHolder.getContext().getAuthentication() == null) {
            authenticate(request);
        }
        chain.doFilter(request, response);
    }

    private void authenticate(HttpServletRequest request) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith(BEARER)) {
            return;
        }

        try {
            AuthenticatedPrincipal principal = tokens.verify(header.substring(BEARER.length()));

            PrincipalResolver resolver = resolvers.get(principal.type());
            if (resolver == null) {
                // A realm this build has no resolver for. Denying is the only safe reading.
                log.warn("no PrincipalResolver for realm {} — request stays unauthenticated",
                        principal.type());
                return;
            }

            Optional<CurrentUser> resolved = resolver.resolve(principal.id());
            if (resolved.isEmpty()) {
                // Unknown, disabled, locked or deleted — the token is genuine but the account may
                // no longer act. This is where revocation actually takes effect.
                log.debug("token verified but the principal may not act: {}", principal.id());
                return;
            }

            CurrentUser user = resolved.get();
            // No Spring authorities: authorization is decided by AuthorizationService against the
            // grants on CurrentUser, not by the filter chain. Copying grants into authorities would
            // create a second, subtly different answer to the same question.
            var authentication = new UsernamePasswordAuthenticationToken(user, null, List.of());
            authentication.setDetails(principal);
            SecurityContextHolder.getContext().setAuthentication(authentication);

        } catch (RuntimeException e) {
            // An invalid token leaves the request unauthenticated. See the class comment.
            log.debug("rejected a bearer token: {}", e.getMessage());
        }
    }
}
