package com.oakebase.inventory.internal.persistence;

import com.oakebase.inventory.api.type.BatchStatus;
import com.oakebase.inventory.internal.domain.Batch;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface BatchRepository extends JpaRepository<Batch, UUID> {

    boolean existsByProductIdAndBatchNo(UUID productId, String batchNo);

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
