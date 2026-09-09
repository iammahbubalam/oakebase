package com.oakebase.platform.api.idempotency;

/**
 * @param body     the operation's result — freshly produced, or deserialised from a prior replay
 * @param status   the status this operation reports, verbatim from whichever run produced {@code body}
 * @param replayed {@code true} if this call did not run {@code operation} — a stored result was
 *                 returned instead. Exists so a future caller can, if it ever wants to, surface
 *                 that fact (a header, say) without {@link IdempotencyGuard} needing to know HTTP
 *                 either way.
 */
public record IdempotentResult<T>(T body, int status, boolean replayed) {
}
