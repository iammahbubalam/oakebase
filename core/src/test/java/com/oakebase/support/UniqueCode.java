package com.oakebase.support;

import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * A code no other test row will share. Units, tax codes, organization codes and usernames are
 * unique across the whole database, and every integration test shares one database, so a code
 * must not collide with any other test's — ever.
 *
 * <p>Replaces {@code prefix + System.nanoTime() % 1_000_000}: a clock value modulo a million
 * repeats every second, and with a few hundred such codes per run two of them landing on the same
 * value is a real (and seen) flake. Eight random base-36 characters is ~2.8 trillion values.
 * Upper case, so it is a valid {@code Code} as it stands.
 */
public final class UniqueCode {

    private UniqueCode() {
    }

    /** For a username, which the login path lower-cases before looking it up — a row inserted with
     *  raw SQL must already be lower case or it can never be signed in to. */
    public static String username(String prefix) {
        return of(prefix).toLowerCase(Locale.ROOT);
    }

    public static String of(String prefix) {
        StringBuilder suffix = new StringBuilder(8);
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < 8; i++) {
            suffix.append(Character.toUpperCase(Character.forDigit(random.nextInt(36), 36)));
        }
        return prefix + suffix;
    }
}
