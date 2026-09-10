package com.oakebase.inventory.internal.persistence;

import com.oakebase.inventory.internal.domain.Batch;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface BatchRepository extends JpaRepository<Batch, UUID> {

    boolean existsByProductIdAndBatchNo(UUID productId, String batchNo);

    List<Batch> findByProductIdOrderByExpiresOnAsc(UUID productId);

    @Query("select b.productId from Batch b where b.id = :id")
    Optional<UUID> findProductIdById(UUID id);

    @Query("select b.status from Batch b where b.id = :id")
    Optional<com.oakebase.inventory.api.type.BatchStatus> findStatusById(UUID id);
}
