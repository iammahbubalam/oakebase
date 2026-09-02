package com.oakebase.identity.internal.persistence;

import com.oakebase.identity.internal.domain.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. Sessions are never read by another module. */
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /**
     * Claims a token for rotation: marks it spent, but <strong>only if it was not already</strong>.
     *
     * <p>Returns 1 to the caller that won and 0 to every other. That single conditional update is
     * what makes rotation safe under concurrency — reading the row, checking it, and then writing
     * is three steps, and under {@code READ COMMITTED} two callers pass the check before either
     * writes. Both then receive a working successor, the family is left with two live branches, and
     * reuse detection never fires. {@code RefreshRaceIT} demonstrates exactly that.
     *
     * <p>Deliberately not a pessimistic {@code SELECT ... FOR UPDATE}. That would hold a row lock
     * for the rest of the transaction, and the device-mismatch path then revokes the whole family
     * from a {@code REQUIRES_NEW} transaction — which would wait for a lock its own caller is
     * holding, and deadlock. A conditional update takes no lock beyond its own statement.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE RefreshToken t SET t.revokedAt = :now, t.lastUsedAt = :now
            WHERE t.tokenHash = :tokenHash AND t.revokedAt IS NULL
            """)
    int claimForRotation(@Param("tokenHash") String tokenHash, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE RefreshToken t SET t.replacedBy = :successorId WHERE t.id = :id")
    int linkReplacement(@Param("id") UUID id, @Param("successorId") UUID successorId);

    /**
     * Revokes every token in a family at once.
     *
     * <p>A bulk update rather than a read-modify-write loop: this runs on the reuse and
     * device-mismatch paths, where the whole point is that nothing in the family survives. Loading
     * rows first would leave a window in which a concurrent refresh rotates one of them.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE RefreshToken t SET t.revokedAt = :now
            WHERE t.familyId = :familyId AND t.revokedAt IS NULL
            """)
    int revokeFamily(@Param("familyId") UUID familyId, @Param("now") Instant now);

    /** Every live session for an account — logout-everywhere, password change, admin revocation. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE RefreshToken t SET t.revokedAt = :now
            WHERE t.accountId = :accountId AND t.revokedAt IS NULL
            """)
    int revokeAllForAccount(@Param("accountId") UUID accountId, @Param("now") Instant now);

    @Query("""
            SELECT t FROM RefreshToken t
            WHERE t.accountId = :accountId AND t.revokedAt IS NULL AND t.expiresAt > :now
            ORDER BY t.issuedAt DESC
            """)
    List<RefreshToken> findLiveSessions(@Param("accountId") UUID accountId,
                                        @Param("now") Instant now);

    Optional<RefreshToken> findByIdAndAccountId(UUID id, UUID accountId);

    /**
     * Deletes rows that can no longer authenticate anything and are past the retention window.
     *
     * <p>Nothing has ever deleted from this table: every sign-in writes a row and every refresh
     * writes another, so it grows with traffic rather than with headcount. The condition is
     * deliberately conservative — a token must be both dead (revoked, or expired) and old. A
     * recently revoked token is evidence: it is what reuse detection points at when explaining how
     * a session was stolen, and deleting it the moment it dies would throw that away.
     */
    @Modifying
    @Query("""
            DELETE FROM RefreshToken t
            WHERE (t.revokedAt IS NOT NULL OR t.expiresAt < :now)
              AND t.issuedAt < :deadIssuedBefore
            """)
    int deleteDeadTokens(@Param("now") Instant now,
                         @Param("deadIssuedBefore") Instant deadIssuedBefore);
}
