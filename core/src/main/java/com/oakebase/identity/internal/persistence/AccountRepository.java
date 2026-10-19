package com.oakebase.identity.internal.persistence;

import com.oakebase.identity.internal.domain.Account;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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


    /** Whether this account sits in this organization, without loading it. */
    boolean existsByIdAndOrganizationId(UUID id, UUID organizationId);

    /**
     * The condition that keeps a super admin out of a list (core plan 38, R6): nobody holds the genuine system role - unless the
     * caller says super admins may be included (the caller is one themselves). The same test {@code PrincipalLookup.isSuperAdminRole} makes, in SQL:
     * a seeded (system), platform-wide role with the reserved code - and, like it, blind to the status of the role and the account.
     */
    String HIDE_SUPER_ADMINS_UNLESS_ALLOWED = """
            AND (:includeSuperAdmins OR NOT EXISTS (
                   SELECT 1 FROM identity.role_assignment ra JOIN identity.role r ON r.id = ra.role_id
                   WHERE ra.account_id = identity.account.id AND r.system_role AND r.organization_id IS NULL
                     AND r.code = 'SUPER_ADMIN'))""";

    /**
     * Staff of one organization, keyset-paged by (username, id) - core plan 18. Scoped and ordered on purpose: the
     * {@code findAll()} this once replaced leaked other organizations' staff and shifted between calls.
     * {@code afterUsername} null = first page. {@code includeSuperAdmins} false hides the super admins (core plan 38).
     */
    @Query(nativeQuery = true, value = """
            SELECT * FROM identity.account
            WHERE organization_id = :organizationId
              AND (CAST(:afterUsername AS varchar) IS NULL
                   OR (username, id) > (CAST(:afterUsername AS varchar), CAST(:afterId AS uuid)))
            """ + HIDE_SUPER_ADMINS_UNLESS_ALLOWED + """
            ORDER BY username, id
            LIMIT :limit""")
    List<Account> page(UUID organizationId, String afterUsername, UUID afterId, int limit, boolean includeSuperAdmins);

    /**
     * As {@link #page}, narrowed to accounts whose username or display name contains the text, case-insensitively (shared board
     * F-008). Substring on both, unlike the code-prefix rule of the catalog searches: a username is a person's login, not a
     * structured code, and "store" should find {@code demo.store}. A company has a few dozen staff, so no trigram index is
     * added - the organization filter already narrows to them.
     */
    @Query(nativeQuery = true, value = """
            SELECT * FROM identity.account
            WHERE organization_id = :organizationId
              AND (lower(username) LIKE :contains ESCAPE '\\' OR lower(display_name) LIKE :contains ESCAPE '\\')
              AND (CAST(:afterUsername AS varchar) IS NULL
                   OR (username, id) > (CAST(:afterUsername AS varchar), CAST(:afterId AS uuid)))
            """ + HIDE_SUPER_ADMINS_UNLESS_ALLOWED + """
            ORDER BY username, id
            LIMIT :limit""")
    List<Account> search(UUID organizationId, String contains, String afterUsername, UUID afterId, int limit,
                         boolean includeSuperAdmins);

    /** The account's organization, without loading the account — for {@code /me}. */
    @Query("select a.organizationId from Account a where a.id = :id")
    Optional<UUID> findOrganizationIdById(UUID id);
}
