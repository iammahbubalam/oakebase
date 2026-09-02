package com.oakebase.identity.internal.service.command;

/**
 * A sign-in attempt.
 *
 * @param username    case-insensitive; normalised so {@code Rahim} and {@code rahim} reach the
 *                    same account
 * @param password    raw. Exists only for the length of the call — never stored, never logged,
 *                    never placed in an error message or an audit entry.
 * @param deviceId    the client's stable per-installation identifier, from {@code X-Device-Id}.
 *                    Required: the refresh token issued here is bound to it, and a binding that
 *                    can be omitted is not a binding.
 * @param deviceLabel a human name for the session list, derived from the User-Agent.
 *                    <strong>Display only</strong> — a User-Agent is caller-supplied and trivially
 *                    forged, so it must never take part in a decision.
 * @param ip          the caller's address, for the session list. Display only, same reasoning.
 */
public record LoginCommand(String username, String password, String deviceId,
                           String deviceLabel, String ip) {
}
