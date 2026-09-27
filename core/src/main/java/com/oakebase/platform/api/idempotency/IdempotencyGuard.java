package com.oakebase.platform.api.idempotency;

import org.jspecify.annotations.Nullable;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Runs a command at most once per {@code (endpoint, idempotencyKey)} pair, ever. Plan 08.
 *
 * <p><strong>Call this from inside an already-{@code @Transactional} application service
 * method</strong> — never from a controller, never on its own. The claim row, the operation, and
 * the completion update must commit or roll back together: if a request fails partway, the claim
 * must not survive (or a legitimate retry would be permanently blocked), and if it succeeds, the
 * claim and the business write must land in the same commit (or a crash between the two would let
 * a retry double-execute). Joining the caller's transaction is what {@code
 * IdempotencyGuardImpl} does simply by being an ordinary {@code @Component} with no transaction
 * annotation of its own — see its javadoc for why that is the opposite of {@code AuditLog}'s
 * shape, deliberately. {@link #execute} refuses to run at all with no transaction active, rather
 * than degrading to autocommit and silently breaking that guarantee.
 *
 * <p><strong>Requires {@code READ COMMITTED} (the project default, spec §14.1) or weaker.</strong>
 * A caller whose transaction opts into {@code REPEATABLE READ} or {@code SERIALIZABLE} will see a
 * concurrent duplicate's claim raise Postgres {@code 40001}, which nothing in
 * {@code GlobalExceptionHandler} maps — an unhandled 500 instead of the intended conflict. Nothing
 * in this codebase raises the isolation level today; state it here so the first caller that ever
 * does knows why.
 *
 * <p><strong>{@code idempotencyKey} is not scoped by caller.</strong> The key is compared as
 * written against every other use of the same {@code endpoint}, by anyone. Two different callers
 * who happen to send the same key for the same command are, by this contract, the same request —
 * the second one's {@code operation} never runs, and it receives the first caller's stored result.
 * If that distinction matters for a given command (it does for almost anything an authenticated
 * caller does), the calling application service must compose a key that already encodes it —
 * {@code currentUser.id() + ":" + idempotencyKey}, say — before calling {@link #execute}. This
 * interface deliberately does not do that itself: it has no notion of "caller" to do it with, and
 * inventing one here would tie a generic mechanism to a security concept it should not need to
 * know about. Found missing from this documentation by the definition-of-done audit, 2026-09-09 —
 * the omission, not the design, was the defect: plan 08 already treats account-scoping as a
 * deliberately deferred decision (spec §7.6's own literal key shape), but did not say plainly what
 * a caller must do instead in the meantime.
 */
public interface IdempotencyGuard {

    /**
     * @param endpoint       a stable identifier for the operation, e.g. {@code "supplier.create"}
     *                       — a command name, not an HTTP route; never parsed, only compared.
     * @param idempotencyKey the caller-supplied {@code Idempotency-Key} header value — see the
     *                       class javadoc on scoping this yourself if the caller's identity matters
     * @param requestPayload hashed, not stored, to detect the same key reused with a different
     *                       request — serialised canonically so insignificant formatting
     *                       differences in what a client sent never produce a false conflict
     * @param successStatus  the status this operation reports on success, stored and replayed
     *                       verbatim; a plain {@code int} so this interface never depends on HTTP
     *                       (rule 5) — the caller (an application service) already knows whether
     *                       its own operation means 200 or 201
     * @param responseType   how a replayed response is deserialised back into {@code T}
     * @param operation      runs at most once, ever, per {@code (endpoint, idempotencyKey)} pair
     * @throws IllegalArgumentException if {@code endpoint} or {@code idempotencyKey} is blank
     * @throws IllegalStateException    if called with no transaction active
     * @throws com.oakebase.platform.api.error.DomainException
     *         {@code COMMON.IDEMPOTENCY_KEY_CONFLICT} if the key was already used with a different
     *         request, or is still being processed by a concurrent caller (in practice, on a single
     *         node, a concurrent caller blocks for the operation's duration and then replays rather
     *         than seeing this — see {@code IdempotencyGuardImpl}'s javadoc); or
     *         {@code COMMON.VALIDATION_FAILED} if {@code endpoint} or {@code idempotencyKey} exceeds
     *         200 characters
     */
    <T> IdempotentResult<T> execute(String endpoint, String idempotencyKey, Object requestPayload,
                                    int successStatus, Class<T> responseType,
                                    Supplier<T> operation);

    /**
     * For a command that <em>accepts</em> an {@code Idempotency-Key} without requiring one — the
     * master-data creates (core plan 19e). With no key the operation simply runs, exactly as before
     * keys were accepted. With one, it goes through {@link #execute}, the key scoped to the caller
     * ({@code callerId + ":" + key}) as the class javadoc requires, so two callers who happen to
     * send the same key never see each other's result.
     */
    default <T> IdempotentResult<T> executeOptional(String endpoint, @Nullable String idempotencyKey,
                                                    UUID callerId, Object requestPayload, int successStatus,
                                                    Class<T> responseType, Supplier<T> operation) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return new IdempotentResult<>(operation.get(), successStatus, false);
        }
        return execute(endpoint, callerId + ":" + idempotencyKey.strip(), requestPayload, successStatus,
                responseType, operation);
    }
}
