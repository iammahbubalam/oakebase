package com.oakebase.identity.internal.service.command;

/**
 * Create a staff account.
 *
 * <p>No email and no phone. Warehouse and delivery staff may have neither, and an administrator
 * creates every account here — there is no self-service sign-up to send a confirmation to.
 *
 * @param password raw, and hashed before it reaches the aggregate. It exists for the length of one
 *                 call and is never stored, logged, or echoed in a response.
 */
public record CreateUserCommand(String username, String password, String displayName) {
}
