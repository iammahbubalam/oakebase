package com.oakebase.identity.internal.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Generating and hashing refresh tokens and device ids.
 *
 * <p><strong>SHA-256, not BCrypt, and that is deliberate.</strong> BCrypt is slow on purpose to
 * make guessing a human-chosen password expensive. These values are 256 bits of output from a
 * cryptographic random generator — there is nothing to guess, and no dictionary to try, so the
 * slowness would buy nothing while costing a quarter-second on every refresh. A fast hash is the
 * right tool for a high-entropy secret; it is the wrong tool for a password, and confusing the two
 * in either direction is a real mistake.
 *
 * <p>The point of hashing at all is the same in both cases: {@code refresh_token} is the most
 * attractive table in this database, and a dump of it must yield neither a working session nor a
 * usable device identifier.
 */
final class TokenHashing {

    /**
     * 256 bits. Long enough that guessing is not a threat model, which is what lets the hash be
     * fast — see the class comment.
     */
    private static final int TOKEN_BYTES = 32;

    private static final SecureRandom RANDOM = new SecureRandom();

    private TokenHashing() {
    }

    /** A fresh token value. Returned once, to the client, and never stored. */
    static String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** Lower-case hex, 64 characters — the width of the {@code token_hash} column. */
    static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            // SHA-256 is required of every JVM. If it is missing, nothing else here is safe either.
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
