package com.oakebase.platform.api.security;

import java.util.Optional;
import java.util.UUID;

/**
 * Turns an authenticated id into a {@link CurrentUser}. One implementation per realm, in the module
 * that owns that population.
 *
 * <p>The filter that reads the token cannot know about {@code ecom} or {@code partner} — the
 * dependency would point the wrong way. So it dispatches on the token's {@code typ} claim to
 * whichever implementation declares that {@link #type()}, and the storefront can be added later
 * without the filter, {@code identity}, or any business module changing.
 *
 * <p>Implementations differ in where grants come from, not in what they return:
 *
 * <ul>
 *   <li>{@code identity} reads stored role assignments</li>
 *   <li>{@code ecom} computes them — a customer's grants are a function of their own id, so
 *       thousands of customers create no rows and need no administration</li>
 * </ul>
 *
 * <p><strong>This is where account status is enforced.</strong> Returning empty for a disabled or
 * locked account is what makes revocation immediate rather than waiting for a token to expire, and
 * it is the reason grants are resolved per request instead of packed into the token.
 */
public interface PrincipalResolver {

    /** The realm this resolver serves. Exactly one implementation per value. */
    PrincipalType type();

    /**
     * @return the caller's identity and grants, or <strong>empty</strong> if the principal is
     *         unknown, disabled, locked or deleted — every one of which must deny. A resolver
     *         never throws to signal "no": absence is the answer.
     */
    Optional<CurrentUser> resolve(UUID principalId);
}
