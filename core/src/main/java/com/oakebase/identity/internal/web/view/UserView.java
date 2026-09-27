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
                       @Nullable Instant lockedUntil, @Nullable Instant lastLoginAt) {

    public static UserView of(Account account) {
        return new UserView(account.getId(), account.getUsername(), account.getDisplayName(),
                account.getStatus(), account.getLockedUntil(), account.getLastLoginAt());
    }
}
