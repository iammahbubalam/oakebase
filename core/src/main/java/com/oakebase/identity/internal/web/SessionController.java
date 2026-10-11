package com.oakebase.identity.internal.web;

import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;
import org.jspecify.annotations.Nullable;
import com.oakebase.identity.internal.domain.RefreshToken;
import com.oakebase.identity.internal.error.IdentityError;
import com.oakebase.identity.internal.service.RefreshTokenService;
import com.oakebase.identity.internal.service.UserService;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.AuthenticatedPrincipal;
import com.oakebase.platform.api.security.AuthorizationService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Seeing and ending sessions.
 *
 * <p>This is the half of the design that makes a thirty-day refresh token defensible. Without it, a
 * lost phone is thirty days of access that nobody can do anything about. A staff member can cut off
 * their own device without waiting for an administrator, and an administrator can do it for someone
 * who has lost theirs.
 */
@RestController
@RequestMapping("/api/v1")
class SessionController {

    private final RefreshTokenService sessions;
    private final AuthorizationService authorization;
    private final UserService users;

    SessionController(RefreshTokenService sessions, AuthorizationService authorization,
                      UserService users) {
        this.sessions = sessions;
        this.authorization = authorization;
        this.users = users;
    }

    /** The caller's own live sessions. Needs no permission: this is their own account. */
    @GetMapping("/me/sessions")
    List<SessionView> mySessions() {
        return view(sessions.liveSessions(authorization.current().id()), currentSessionId());
    }

    /**
     * Ends one of the caller's own sessions.
     *
     * <p>404 rather than 403 for a session belonging to someone else — the lookup is scoped by the
     * caller's account id, so another user's session id is simply not found. A 403 would confirm
     * the session exists (rule 15).
     */
    @DeleteMapping("/me/sessions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    ResponseEntity<Void> endMySession(@PathVariable UUID id) {
        if (!sessions.revokeSession(authorization.current().id(), id)) {
            throw new DomainException(IdentityError.SESSION_NOT_FOUND,
                    "No such active session for this account.");
        }
        return ResponseEntity.noContent().build();
    }

    /*
     * Ends every session for another account — the lost-phone answer.
     *
     * <p>Permissioned and scoped like everything else. {@code scope} names where the caller claims
     * the authority: an administrator over one organization must not be able to sign out staff
     * belonging to another.
     */
    /**
     * Sign an account out everywhere — the immediate half of a dismissal.
     *
     * <p>Delegates to the service so the organization check lives with the other administrative
     * rules rather than in a controller. It used to check {@code SESSION_REVOKE} against an
     * organization the caller named and then revoke by an account id nobody had related to it,
     * which let an administrator of one organization log out another organization's staff.
     */
    @PostMapping("/users/{accountId}/revoke-sessions")
    RevocationView revokeSessionsFor(@PathVariable UUID accountId,
                                     @RequestParam UUID organizationId) {
        return new RevocationView(users.revokeSessions(organizationId, accountId));
    }

    /**
     * The sign-in session the presented access token was minted for, or {@code null} for a token
     * that carries none (issued before sessions were named in it — it expires within minutes).
     */
    private static @Nullable UUID currentSessionId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getDetails() instanceof AuthenticatedPrincipal principal
                ? principal.sessionId() : null;
    }

    private static List<SessionView> view(List<RefreshToken> tokens, @Nullable UUID currentSession) {
        return tokens.stream()
                .map(token -> new SessionView(token.getId(), token.getDeviceLabel(),
                        token.getIpLastSeen(), token.getIssuedAt(), token.getLastUsedAt(),
                        token.getExpiresAt(), token.getFamilyId().equals(currentSession)))
                .toList();
    }

    /**
     * A session, as a person recognises it.
     *
     * <p>Carries no token hash, no device id hash and no family id. Someone reading their own
     * session list has no use for any of them, and a response is a place where things leak.
     *
     * @param current whether this is the session the request itself is signed in with — ending it
     *                signs the caller out
     */
    record SessionView(UUID id, @Nullable String device, @Nullable String lastSeenFrom, Instant signedInAt,
                       @Nullable Instant lastUsedAt, Instant expiresAt, boolean current) {
    }

    record RevocationView(int sessionsEnded) {
    }
}
