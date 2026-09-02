package com.oakebase.identity.internal.service;

import com.oakebase.identity.internal.domain.Account;
import com.oakebase.identity.internal.persistence.AccountRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.UUID;

/**
 * Records the outcome of a sign-in attempt, in a transaction of its own.
 *
 * <p><strong>A separate bean for a reason that is easy to get wrong and impossible to see.</strong>
 * Recording a <em>failed</em> attempt is a write that must survive the failure. If it happened
 * inside a transactional {@code login()}, the {@code DomainException} rejecting the login would
 * roll that write back with everything else, and the counter would return to zero after every
 * attempt — so an account could never lock, no matter how many passwords were tried. Nothing would
 * report it: the login is correctly rejected each time, the code reads as if it counts, and only a
 * test that looks at the row afterwards can tell the difference.
 *
 * <p>It cannot be a method on {@code AuthenticationService} either. Spring's proxy does not
 * intercept a call an object makes to itself, so a {@code @Transactional} method invoked from
 * {@code login()} would inherit the caller's transaction — and be rolled back with it — rather than
 * opening its own. Crossing a bean boundary is what makes the annotation take effect.
 */
@Service
class LoginAttempts {

    private final AccountRepository accounts;

    LoginAttempts(AccountRepository accounts) {
        this.accounts = accounts;
    }

    /**
     * @return true if this failure locked the account, so the caller can log the lockout rather
     *         than infer it
     */
    @Transactional
    boolean recordFailure(UUID accountId, int maxAttempts, Duration lockFor) {
        // Locked for the transaction: see AccountRepository.findByIdForUpdate. Without it,
        // parallel attempts collide on @Version and the losers are never counted, which
        // makes the lockout avoidable by guessing in parallel instead of in sequence.
        Account account = accounts.findByIdForUpdate(accountId).orElse(null);
        if (account == null) {
            // Deleted between the lookup and here. Nothing to count against.
            return false;
        }
        boolean locked = account.recordFailedLogin(maxAttempts, lockFor);
        accounts.save(account);
        return locked;
    }

    @Transactional
    void recordSuccess(UUID accountId) {
        accounts.findByIdForUpdate(accountId).ifPresent(account -> {
            account.recordSuccessfulLogin();
            accounts.save(account);
        });
    }
}
