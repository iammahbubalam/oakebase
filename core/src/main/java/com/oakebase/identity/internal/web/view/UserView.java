package com.oakebase.identity.internal.web.view;

import org.jspecify.annotations.Nullable;
import com.oakebase.identity.internal.domain.Account;
import com.oakebase.identity.internal.domain.AccountStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * A staff account, as an administrator sees it.
 *
 * <p>No password hash, and no lockout counter. The hash has no legitimate reader, and the counter
 * would tell anyone who can list users how close each account is to locking.
 */
public record UserView(UUID id, String username, String displayName, AccountStatus status,
                       @Nullable Instant lockedUntil, @Nullable Instant lastLoginAt,
                       /* The caller may reset this account's password, disable or enable it, end its sessions and revoke its
                          roles (core plan 38, rule R5: you administer only an account you hold at least all the powers of).
                          A screen offers those actions only when this is true; the server refuses them otherwise. */
                       boolean manageable) {

    public static UserView of(Account account, boolean manageable) {
        return new UserView(account.getId(), account.getUsername(), account.getDisplayName(),
                account.getStatus(), account.getLockedUntil(), account.getLastLoginAt(), manageable);
    }
}
