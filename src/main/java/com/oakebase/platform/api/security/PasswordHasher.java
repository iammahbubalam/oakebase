package com.oakebase.platform.api.security;

/**
 * Hashes and checks passwords.
 *
 * <p>Published as a contract for the same reason {@link AuthorizationService} is: {@code identity}
 * needs it to authenticate, and {@code identity} may not reach into {@code platform.internal}. The
 * algorithm and its cost are a platform decision and stay there.
 *
 * <p>This exists so a caller cannot accidentally choose the algorithm. There is one implementation
 * and there is meant to be one — the interface marks a module boundary, not a plug-in point.
 */
public interface PasswordHasher {

    /**
     * @return the value to store. Never returns, logs or retains the raw password.
     * @throws com.oakebase.platform.api.error.DomainException
     *         {@code COMMON.VALIDATION_FAILED} if the password is too short, or long enough that
     *         the algorithm would silently ignore part of it.
     */
    String hash(String rawPassword);

    /** False rather than an exception for a null or malformed stored hash: this answers a login. */
    boolean matches(String rawPassword, String storedHash);
}
