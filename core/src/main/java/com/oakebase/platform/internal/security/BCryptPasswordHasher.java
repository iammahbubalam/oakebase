package com.oakebase.platform.internal.security;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.PasswordHasher;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * BCrypt, cost 12.
 *
 * <p>Cost 12 is roughly a quarter-second per hash on current hardware. That is deliberate: it is
 * imperceptible on a login and ruinous for an attacker working through a stolen table of hashes.
 * Raising the cost later is safe — the cost is encoded in each stored hash, so old and new hashes
 * verify side by side and accounts re-hash as people sign in.
 */
@Component
class BCryptPasswordHasher implements PasswordHasher {

    /**
     * Set by the owner of this system, and shorter than any published recommendation (NIST asks for
     * eight). It is recorded here rather than argued: staff enter this on warehouse phones, and a
     * longer minimum in this setting produces written-down passwords, which is the worse failure.
     * Lockout after five attempts is what carries the weight instead — see {@code Account}.
     *
     * <p>This is the last guard, not the policy: since core plan 33 the identity module's {@code PasswordPolicy} sits in
     * front of it on every create and change with a minimum of 8, a deny-list and an own error code. Lower that
     * one constant, not this, if the owner wants the phone-friendly 5 back.
     */
    private static final int MIN_LENGTH = 5;

    /**
     * BCrypt hashes at most 72 bytes and <strong>silently ignores the rest</strong>. Without this
     * check a 200-character passphrase would be no stronger than its first 72 bytes, and two
     * different long passwords sharing a prefix would both verify. Bytes, not characters: Bangla is
     * three bytes per character in UTF-8, so a 30-character Bangla password is already 90 bytes.
     */
    private static final int MAX_BYTES = 72;

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);

    /** @return the hash to store. The raw password is never returned, logged or kept. */
    @Override
    public String hash(String rawPassword) {
        validate(rawPassword);
        return encoder.encode(rawPassword);
    }

    /**
     * Constant-time in BCrypt itself, and deliberately performed even when the account does not
     * exist — see {@code AuthenticationService}, which hashes against a dummy so that a missing
     * username and a wrong password take the same time to answer.
     */
    @Override
    public boolean matches(String rawPassword, String storedHash) {
        if (rawPassword == null || storedHash == null) {
            return false;
        }
        return encoder.matches(rawPassword, storedHash);
    }

    private static void validate(String rawPassword) {
        if (rawPassword == null || rawPassword.length() < MIN_LENGTH) {
            throw new DomainException(CommonError.VALIDATION_FAILED,
                    "Password must be at least " + MIN_LENGTH + " characters.",
                    Map.of("field", "password", "minimum", MIN_LENGTH));
        }
        int bytes = rawPassword.getBytes(StandardCharsets.UTF_8).length;
        if (bytes > MAX_BYTES) {
            throw new DomainException(CommonError.VALIDATION_FAILED,
                    "Password must be at most " + MAX_BYTES + " bytes; this one is " + bytes
                            + ". Anything beyond that is ignored rather than hashed.",
                    Map.of("field", "password", "maximumBytes", MAX_BYTES));
        }
    }
}
