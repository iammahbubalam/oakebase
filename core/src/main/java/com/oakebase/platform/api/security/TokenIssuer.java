package com.oakebase.platform.api.security;

import org.jspecify.annotations.Nullable;

import java.util.UUID;

/**
 * Issues and checks access tokens.
 *
 * <p>A token carries <em>who</em> and nothing else — no roles, no permissions, no scopes. A token is
 * a snapshot and authorization is not: permissions travelling inside one would survive until it
 * expired, so a dismissed employee would keep them. Grants are resolved from the database on every
 * request instead, which is what makes revocation immediate.
 *
 * <p>Published for the module boundary — {@code identity} issues tokens at login and may not import
 * {@code platform.internal}. Which algorithm signs them, and how the key is handled, stays inside
 * {@code platform} where it belongs.
 */
public interface TokenIssuer {

    /**
     * @param type      which realm the principal belongs to. Travels in the token so the filter can
     *                  dispatch to the right {@link PrincipalResolver} without knowing that
     *                  {@code ecom} or {@code partner} exist.
     * @param principalId becomes the {@code sub} claim
     */
    String issue(PrincipalType type, UUID principalId);

    /** As {@link #issue(PrincipalType, UUID)}, recording the sign-in session the token belongs to. */
    String issue(PrincipalType type, UUID principalId, @Nullable UUID sessionId);

    /**
     * @return the realm and id the token asserts — not yet checked against the database
     * @throws com.oakebase.platform.api.error.DomainException
     *         {@code COMMON.UNAUTHENTICATED} for every failure alike — malformed, wrong signature,
     *         expired, or the wrong kind of token. Telling them apart would tell an attacker which
     *         part of a forgery to correct.
     */
    AuthenticatedPrincipal verify(String token);
}
