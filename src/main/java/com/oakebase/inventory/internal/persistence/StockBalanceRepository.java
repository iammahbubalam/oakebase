package com.oakebase.inventory.internal.persistence;

import com.oakebase.inventory.internal.domain.StockBalance;
import com.oakebase.inventory.internal.domain.StockBalanceId;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Module-private. Every mutating call site locks the row it is about to change first — see the
 * {@link #findForUpdate} javadoc — because {@code @Version} alone answers "did someone else change
 * this since I read it" only after the fact; the concurrency proof (test 4) needs the second writer
 * to block and observe the first writer's result, not merely fail its own commit.
 */
public interface StockBalanceRepository extends JpaRepository<StockBalance, StockBalanceId> {

    /**
     * {@code SELECT ... FOR UPDATE} on the one row a movement is about to change. Blocks a
     * concurrent caller for the same triple until this transaction commits or rolls back — the
     * mechanism spec §14.2 names for "two deliveries issue the last unit," applied here to
     * adjustments and transfers. Absent (no row yet) is a real, valid outcome: the caller creates
     * one via {@link StockBalance#zero}.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from StockBalance b "
            + "where b.warehouseId = :warehouseId and b.productId = :productId and b.batchId = :batchId")
    Optional<StockBalance> findForUpdate(@Param("warehouseId") UUID warehouseId,
                                         @Param("productId") UUID productId,
                                         @Param("batchId") UUID batchId);

    Optional<StockBalance> findByWarehouseIdAndProductIdAndBatchId(
            UUID warehouseId, UUID productId, UUID batchId);

    List<StockBalance> findByWarehouseIdAndProductId(UUID warehouseId, UUID productId);
}
