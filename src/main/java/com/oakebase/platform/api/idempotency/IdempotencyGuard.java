package com.oakebase.platform.api.idempotency;

import java.util.function.Supplier;

/**
 * Runs a command at most once per {@code (endpoint, idempotencyKey)} pair, ever. Plan 08.
 *
 * <p><strong>Call this from inside an already-{@code @Transactional} application service
 * method</strong> — never from a controller, never on its own. The claim row, the operation, and
 * the completion update must commit or roll back together: if a request fails partway, the claim
 * must not survive (or a legitimate retry would be permanently blocked), and if it succeeds, the
 * claim and the business write must land in the same commit (or a crash between the two would let
 * a retry double-execute). Joining the caller's transaction is what {@link
 * com.oakebase.platform.internal.idempotency.IdempotencyGuardImpl} does simply by
 * being an ordinary {@code @Component} with no transaction annotation of its own — see its javadoc
 * for why that is the opposite of {@code AuditLog}'s shape, deliberately.
 */
public interface IdempotencyGuard {

    /**
     * @param endpoint       a stable identifier for the operation, e.g. {@code "supplier.create"}
     *                       — a command name, not an HTTP route; never parsed, only compared.
     * @param idempotencyKey the caller-supplied {@code Idempotency-Key} header value
     * @param requestPayload hashed, not stored, to detect the same key reused with a different
     *                       request — serialised canonically so insignificant formatting
     *                       differences in what a client sent never produce a false conflict
     * @param successStatus  the status this operation reports on success, stored and replayed
     *                       verbatim; a plain {@code int} so this interface never depends on HTTP
     *                       (rule 5) — the caller (an application service) already knows whether
     *                       its own operation means 200 or 201
     * @param responseType   how a replayed response is deserialised back into {@code T}
     * @param operation      runs at most once, ever, per {@code (endpoint, idempotencyKey)} pair
     * @throws com.oakebase.platform.api.error.DomainException
     *         {@code COMMON.IDEMPOTENCY_KEY_CONFLICT} if the key was already used with a different
     *         request, or is still being processed by a concurrent caller
     */
    <T> IdempotentResult<T> execute(String endpoint, String idempotencyKey, Object requestPayload,
                                    int successStatus, Class<T> responseType,
                                    Supplier<T> operation);
}
