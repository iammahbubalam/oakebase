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
}
