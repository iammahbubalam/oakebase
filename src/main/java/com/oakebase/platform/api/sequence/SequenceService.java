package com.oakebase.platform.api.sequence;

/**
 * Gapless per-scope counters — the mechanism spec §14.3 designed {@code platform.document_sequence}
 * for, reserved in {@code V1__baseline.sql} and unused until now. {@code accounting}'s
 * {@code entry_no} is the first caller; every {@code purchasing}/{@code sales} document number
 * will use it too.
 *
 * <p><strong>Call this from inside an already-{@code @Transactional} application service
 * method.</strong> The counter row is locked {@code FOR UPDATE} and the lock must be held until
 * the caller commits — otherwise the value it just took could be handed to a second caller before
 * the first document exists. {@link #nextValue} refuses to run with no transaction active rather
 * than degrade to autocommit and break that guarantee. Joining the caller's transaction is what
 * the implementation does by being a plain {@code @Component} with no transaction annotation of
 * its own — the same shape as {@code IdempotencyGuard}.
 *
 * <p><strong>Gapless is by construction</strong> — the {@code FOR UPDATE} serialises the series,
 * which is the deliberate trade spec §14.3 names (Q-1). If an accountant later confirms gaps are
 * permitted for a given series, that series moves to a Postgres sequence and the serialisation
 * disappears — no schema change, no change to callers that only read the returned value.
 */
public interface SequenceService {

    /**
     * The next raw value for this counter, then advances it. Creates the counter at 1 if it does
     * not exist yet.
     *
     * @throws IllegalStateException if called with no transaction active
     */
    long nextValue(SequenceRef ref);

    /**
     * {@link #nextValue} rendered as {@code prefix + zero-padded(value, 6)} — e.g.
     * {@code "JE-2026-000042"}. Advances the counter exactly once.
     */
    default String next(SequenceRef ref) {
        return ref.prefix() + String.format("%06d", nextValue(ref));
    }
}
