package com.oakebase.identity.internal.persistence;

import com.oakebase.identity.internal.domain.Account;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. No other module reaches accounts; they ask {@code AuthorizationService}. */
public interface AccountRepository extends JpaRepository<Account, UUID> {

    Optional<Account> findByUsername(String username);

    /**
     * Loads an account for a write that must not be lost, taking a row lock until the transaction
     * ends.
     *
     * <p>Recording a failed sign-in is a load-modify-save against a {@code @Version}ed row, so two
     * attempts arriving together collide. Optimistically that surfaces as an
     * {@code ObjectOptimisticLockingFailureException} — a 412 where the caller expected a 401,
     * telling them the request conflicted rather than that the password was wrong — and, far worse,
     * <strong>the losing attempt is never counted</strong>. Lockout could then be evaded entirely
     * by sending guesses in parallel rather than in sequence, which is what an attacker does
     * anyway. {@code LoginRaceIT} demonstrates it.
     *
     * <p>Pessimistic rather than a retry loop: the contention is per account and already bounded by
     * the rate limiter, so serialising is cheap, and it keeps the lockout rule in the aggregate
     * instead of expressing it as a conditional UPDATE.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Account a WHERE a.id = :id")
    Optional<Account> findByIdForUpdate(@Param("id") UUID id);

    boolean existsByUsername(String username);

    /**
     * Staff of one organization, bounded and deterministically ordered.
     *
     * <p>Replaces {@code findAll()} behind {@code GET /api/v1/users}, which returned every account
     * in the deployment with no limit and no {@code ORDER BY} — so the page leaked other
     * organizations' staff and its contents shifted between calls.
     */
    List<Account> findByOrganizationIdOrderByUsernameAsc(UUID organizationId, Pageable page);

    /** Whether this account sits in this organization, without loading it. */
    boolean existsByIdAndOrganizationId(UUID id, UUID organizationId);
}
