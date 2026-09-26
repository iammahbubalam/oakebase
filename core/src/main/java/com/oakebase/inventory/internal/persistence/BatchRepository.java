package com.oakebase.inventory.internal.persistence;

import com.oakebase.inventory.api.type.BatchStatus;
import com.oakebase.inventory.internal.domain.Batch;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface BatchRepository extends JpaRepository<Batch, UUID> {

    boolean existsByProductIdAndBatchNo(UUID productId, String batchNo);

    Optional<Batch> findByProductIdAndBatchNo(UUID productId, String batchNo);

    /**
     * {@code ON CONFLICT DO NOTHING} on {@code batch_no_unique (product_id, batch_no)} — not a
     * read-then-insert, which plan 12's design review proved live loses the caller's entire
     * transaction to a {@code DuplicateKeyException} when two callers race to create the same
     * batch. The identical pattern {@code StockBalanceRepository.insertIfAbsent} already uses.
     */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO inventory.batch (product_id, batch_no, manufactured_on, expires_on)
            VALUES (:productId, :batchNo, :manufacturedOn, :expiresOn)
            ON CONFLICT (product_id, batch_no) DO NOTHING
            """)
    void insertIfAbsent(@Param("productId") UUID productId, @Param("batchNo") String batchNo,
                        @Param("manufacturedOn") LocalDate manufacturedOn,
                        @Param("expiresOn") LocalDate expiresOn);

    List<Batch> findByProductIdAndStatusOrderByExpiresOnAsc(UUID productId, BatchStatus status);

    @Query("select b.status from Batch b where b.id = :id")
    Optional<BatchStatus> findStatusById(UUID id);

    /**
     * Keyset page, soonest expiry first — core plan 18. A batch with no expiry sorts last, as
     * {@link #NO_EXPIRY}, so the sort key is never null. {@code status} null = every status, including {@code EXPIRED}/{@code BLOCKED} —
     * a set that grows without bound over a product's life, so the HTTP list asks for it only on
     * an explicit opt-in. Two queries, not one {@code :after is null or ...}: Postgres cannot type a null date parameter.
     */
    @Query("""
            select b from Batch b where b.productId = :productId and (:status is null or b.status = :status)
            order by coalesce(b.expiresOn, :noExpiry) asc, b.id asc""")
    List<Batch> firstPage(UUID productId, BatchStatus status, LocalDate noExpiry, Limit limit);

    @Query("""
            select b from Batch b where b.productId = :productId and (:status is null or b.status = :status)
              and (coalesce(b.expiresOn, :noExpiry) > :afterExpiry
                   or (coalesce(b.expiresOn, :noExpiry) = :afterExpiry and b.id > :afterId))
            order by coalesce(b.expiresOn, :noExpiry) asc, b.id asc""")
    List<Batch> pageAfter(UUID productId, BatchStatus status, LocalDate noExpiry, LocalDate afterExpiry,
                          UUID afterId, Limit limit);

    /** Stands in for a missing expiry in {@link #firstPage}/{@link #pageAfter}: later than any real one. */
    LocalDate NO_EXPIRY = LocalDate.of(9999, 12, 31);
}
