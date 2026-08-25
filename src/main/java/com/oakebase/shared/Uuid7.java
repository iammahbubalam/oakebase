package com.oakebase.shared;

import java.security.SecureRandom;
import java.util.UUID;

/**
 * Generates UUIDv7 identifiers — 48 bits of Unix millisecond timestamp followed by random bits,
 * per RFC 9562.
 *
 * <p>Time-ordered, which is the whole point: a random UUIDv4 primary key scatters B-tree inserts
 * across the index and destroys write locality, while a v7 key appends. PostgreSQL 18 has a native
 * {@code uuidv7()}, but ids are generated here in the application so that an aggregate has its
 * identity before it is persisted, and so that a client could supply one if offline capture is ever
 * added.
 *
 * <p>See spec §7.2 and open question Q-2.
 */
public final class Uuid7 {

    private static final SecureRandom RANDOM = new SecureRandom();

    private static final long TIMESTAMP_MASK = 0xFFFF_FFFF_FFFFL;
    private static final long VERSION_7 = 0x7000L;
    private static final long VARIANT_RFC_9562 = 0x8000_0000_0000_0000L;
    private static final long RAND_B_MASK = 0x3FFF_FFFF_FFFF_FFFFL;

    private Uuid7() {
    }

    public static UUID generate() {
        return generateAt(System.currentTimeMillis());
    }

    /**
     * Visible for testing: generates a v7 UUID stamped with the supplied epoch millisecond value,
     * so ordering can be asserted without sleeping.
     */
    static UUID generateAt(long epochMilli) {
        // most significant bits: 48-bit timestamp | 4-bit version | 12 random bits
        long msb = ((epochMilli & TIMESTAMP_MASK) << 16) | VERSION_7 | RANDOM.nextInt(0x1000);

        // least significant bits: 2-bit variant | 62 random bits
        long lsb = (RANDOM.nextLong() & RAND_B_MASK) | VARIANT_RFC_9562;

        return new UUID(msb, lsb);
    }

    /** The millisecond timestamp embedded in a v7 UUID. */
    public static long timestampOf(UUID uuid) {
        if (uuid.version() != 7) {
            throw new IllegalArgumentException("not a UUIDv7: " + uuid);
        }
        return uuid.getMostSignificantBits() >>> 16;
    }
}
