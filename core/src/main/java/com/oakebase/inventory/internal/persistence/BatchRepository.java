package com.oakebase.inventory.internal.persistence;

import com.oakebase.inventory.api.type.BatchStatus;
import com.oakebase.inventory.internal.domain.Batch;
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

    /**
     * Every batch of a product — including {@code EXPIRED}/{@code BLOCKED}. Grows without bound
     * over a product's life ({@code EXPIRED} is terminal, never deleted), so the HTTP list defaults
     * to {@link #findByProductIdAndStatusOrderByExpiresOnAsc} with {@code ACTIVE} and only calls
     * this on an explicit opt-in.
     */
    List<Batch> findByProductIdOrderByExpiresOnAsc(UUID productId);

    List<Batch> findByProductIdAndStatusOrderByExpiresOnAsc(UUID productId, BatchStatus status);

    @Query("select b.status from Batch b where b.id = :id")
    Optional<BatchStatus> findStatusById(UUID id);
}
