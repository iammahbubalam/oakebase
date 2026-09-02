package com.oakebase.platform.internal.security;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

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

    SecurityConfig(JwtAuthenticationFilter jwtFilter) {
        this.jwtFilter = jwtFilter;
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
                        // Everything else is closed. A new endpoint is unreachable until
                        // someone deliberately opens it; the inverse — permit whatever is not
                        // listed — leaves a forgotten endpoint exposed with nothing to say so.
                        .anyRequest().authenticated())
                // Before the anonymous filter, so a bearer token is read while there is still no
                // authentication in the context to overwrite.
                .addFilterBefore(jwtFilter, AnonymousAuthenticationFilter.class)
                // 401 with an empty body rather than a redirect to a login page: this is an API,
                // and the default entry point would answer a missing token with an HTML form.
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .build();
    }
}
