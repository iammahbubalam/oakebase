package com.oakebase.identity.internal.web;

import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;
import com.oakebase.identity.internal.service.AuthenticationService;
import com.oakebase.identity.internal.service.RefreshTokenService;
import com.oakebase.identity.internal.service.command.LoginCommand;
import com.oakebase.identity.internal.web.request.LoginRequest;
import com.oakebase.identity.internal.web.request.RefreshRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Sign in, refresh, sign out.
 *
 * <p>Maps request to command and result to response, and nothing else — no rule about who may sign
 * in appears here. A controller is one entry point among several, and a check placed here would be
 * absent from every other one.
 *
 * <p>{@code /auth/**} is the only unauthenticated part of {@code /api/v1}: signing in and refreshing
 * are, by definition, what someone does when they cannot authenticate yet.
 */
@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

    /**
     * The client's stable per-installation identifier. Generated once and kept in Keychain,
     * Keystore or {@code localStorage} — not derived from anything about the browser, because a
     * fingerprint changes on upgrade and would log honest users out.
     */
    private static final String DEVICE_ID = "X-Device-Id";

    private final AuthenticationService authentication;
    private final RefreshTokenService sessions;

    AuthController(AuthenticationService authentication, RefreshTokenService sessions) {
        this.authentication = authentication;
        this.sessions = sessions;
    }

    @PostMapping("/login")
    ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request,
                                        @RequestHeader(value = DEVICE_ID, required = false)
                                        String deviceId,
                                        @RequestHeader(value = HttpHeaders.USER_AGENT,
                                                required = false) String userAgent,
                                        HttpServletRequest http) {

        var result = authentication.login(new LoginCommand(
                request.username(), request.password(), deviceId, label(userAgent), ip(http)));

        return tokens(result);
    }

    @PostMapping("/refresh")
    ResponseEntity<TokenResponse> refresh(@Valid @RequestBody RefreshRequest request,
                                          @RequestHeader(value = DEVICE_ID, required = false)
                                          String deviceId,
                                          HttpServletRequest http) {

        return tokens(authentication.refresh(request.refreshToken(), deviceId, ip(http)));
    }

    /**
     * Ends this one session. Always 204, even for a token that was already invalid: signing out is
     * idempotent, and a client retrying after a dropped response must not be told it failed.
     */
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    ResponseEntity<Void> logout(@Valid @RequestBody RefreshRequest request) {
        sessions.revoke(request.refreshToken());
        return ResponseEntity.noContent().build();
    }

    private static ResponseEntity<TokenResponse> tokens(AuthenticationService.LoginResult result) {
        return ResponseEntity.ok()
                // Tokens must never be cached — not by a browser, not by a proxy in between.
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(new TokenResponse(result.accessToken(), result.refreshToken(), "Bearer",
                        result.accountId(), result.displayName()));
    }

    /**
     * A short, human-readable name for the session list. Truncated to the column width and never
     * interpreted: it is displayed, and a User-Agent is whatever the caller chose to send.
     */
    private static String label(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return null;
        }
        return userAgent.length() > 100 ? userAgent.substring(0, 100) : userAgent;
    }

    /**
     * Display only, and taken from the socket rather than {@code X-Forwarded-For}. A forwarded
     * header is caller-supplied unless a trusted proxy is configured to overwrite it, and treating
     * one as fact would put an attacker's chosen string into the session list.
     */
    private static String ip(HttpServletRequest request) {
        String address = request.getRemoteAddr();
        return address == null || address.length() > 45 ? null : address;
    }

    /**
     * @param refreshToken returned exactly once. Only its hash is stored, so neither this system
     *                     nor anyone reading its database can produce it again.
     * @param tokenType    always {@code Bearer}, so a client library can be configured from the
     *                     response rather than from a hardcoded assumption.
     */
    record TokenResponse(String accessToken, String refreshToken, String tokenType,
                         UUID accountId, String displayName) {
    }
}
