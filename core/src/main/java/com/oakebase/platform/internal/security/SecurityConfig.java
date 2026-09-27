package com.oakebase.platform.internal.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.time.Duration;
import java.util.List;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

/**
 * The filter chain: stateless, deny by default.
 *
 * <p>Three settings, each with a reason rather than a convention behind it:
 *
 * <ul>
 *   <li><strong>Stateless.</strong> No {@code HttpSession}, so there is no server-side session to
 *       fixate and no sticky-session requirement if this is ever run as more than one instance.</li>
 *   <li><strong>CSRF disabled.</strong> Correct <em>only</em> because credentials travel in an
 *       {@code Authorization} header, which a browser does not attach automatically. The moment any
 *       token is moved into a cookie this becomes a live vulnerability rather than a dead setting,
 *       and this comment is the warning attached to that decision.</li>
 *   <li><strong>Deny by default.</strong> {@code anyRequest().authenticated()} means a new
 *       endpoint is closed until someone opens it. The inverse leaves a forgotten endpoint open,
 *       and nothing fails to draw attention to it.</li>
 * </ul>
 *
 * <p>Authentication established here answers <em>who</em>. <em>What they may do</em> is decided by
 * {@code AuthorizationService} in the application service — never here, and never with
 * {@code @PreAuthorize}: scheduled jobs, event handlers and import routines never pass through a
 * filter chain, and a check living only in the web layer silently exempts every one of them.
 *
 * <p>This chain establishes <em>authentication</em> only. <em>Authorization</em> — which permission,
 * in which scope — is checked in the application service, not here and not with
 * {@code @PreAuthorize}: scheduled jobs, event handlers and import routines never pass through a
 * filter chain, and a check that lives only in the web layer silently exempts all of them.
 */
@Configuration
@EnableConfigurationProperties(JwtProperties.class)
class SecurityConfig {

    private final JwtAuthenticationFilter jwtFilter;
    private final AuthRateLimitFilter rateLimitFilter;
    private final ApiAuthenticationEntryPoint unauthenticated;

    SecurityConfig(JwtAuthenticationFilter jwtFilter, AuthRateLimitFilter rateLimitFilter,
                   ApiAuthenticationEntryPoint unauthenticated) {
        this.jwtFilter = jwtFilter;
        this.rateLimitFilter = rateLimitFilter;
        this.unauthenticated = unauthenticated;
    }

    /**
     * The CORS allow-list, read from configuration.
     *
     * <p>Without this bean {@code .cors(withDefaults())} finds no {@code CorsConfigurationSource}
     * and does nothing at all — the call reads like a control and is a no-op, which is worse than
     * omitting it, and {@code CORS_ORIGINS} sat in {@code .env.example} unused. An explicit
     * allow-list, never {@code *}: with credentials in an {@code Authorization} header a wildcard
     * origin would let any site on the internet script a logged-in browser against this API.
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${oakebase.security.cors.allowed-origins:}") List<String> allowedOrigins) {

        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(allowedOrigins);
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of(
                HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE, HttpHeaders.IF_MATCH,
                "X-Device-Id", "X-Correlation-Id", "Idempotency-Key"));
        // ETag must be readable by the browser, or If-Match round-trips silently stop working:
        // fetch() hides every response header that is not explicitly exposed.
        configuration.setExposedHeaders(List.of(HttpHeaders.ETAG, "X-Correlation-Id"));
        // No allowCredentials: tokens travel in a header, not a cookie. Turning it on would only
        // be needed for cookie auth, which would also make CSRF apply again.
        configuration.setMaxAge(Duration.ofMinutes(30));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        return http
                .csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        // Sign-in: reachable without a token by definition.
                        .requestMatchers("/api/v1/auth/**").permitAll()
                        // The public key. Published material — see JwksController.
                        .requestMatchers("/.well-known/jwks.json").permitAll()
                        // Liveness for the container runtime, which holds no credential.
                        // `health` only: `env`, `beans` and `heapdump` stay closed (spec §15).
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        // The API's own shape, not its data — no row, balance or record is
                        // reachable through these paths. Gating them behind a token would make
                        // the UI itself unloadable (a plain browser GET carries no Authorization
                        // header), so they're public like the JWKS endpoint above; every actual
                        // operation still needs a real token, entered once via "Authorize".
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**",
                                "/v3/api-docs", "/v3/api-docs/**", "/v3/api-docs.yaml").permitAll()
                        // Everything else is closed. A new endpoint is unreachable until
                        // someone deliberately opens it; the inverse — permit whatever is not
                        // listed — leaves a forgotten endpoint exposed with nothing to say so.
                        .anyRequest().authenticated())
                // Before the anonymous filter, so a bearer token is read while there is still no
                // authentication in the context to overwrite.
                .addFilterBefore(jwtFilter, AnonymousAuthenticationFilter.class)
                // Before the authentication filter, and therefore before any password is hashed:
                // the BCrypt work is the cost being defended against.
                .addFilterBefore(rateLimitFilter, JwtAuthenticationFilter.class)
                // 401 with an empty body rather than a redirect to a login page: this is an API,
                // and the default entry point would answer a missing token with an HTML form.
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(unauthenticated)
                        .accessDeniedHandler(unauthenticated))
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .build();
    }
}
