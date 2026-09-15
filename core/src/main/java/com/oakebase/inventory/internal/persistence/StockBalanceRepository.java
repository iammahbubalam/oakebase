package com.oakebase.inventory.internal.persistence;

import com.oakebase.inventory.internal.domain.StockBalance;
import com.oakebase.inventory.internal.domain.StockBalanceId;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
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

    /**
     * Creates the zero-quantity row for this triple if it does not exist yet, doing nothing if it
     * does. {@code ON CONFLICT DO NOTHING} so two transactions racing to post the very first
     * movement for a brand-new (warehouse, product, batch) — a GRN receiving a new batch while
     * anything else touches it — both proceed: one inserts, the other's insert is a silent no-op,
     * and both then {@link #findForUpdate} the same row and serialise on its lock. The alternative
     * (catch the PK violation and retry) cannot work: PostgreSQL aborts the whole transaction on
     * the failed insert, so nothing can run afterward without a savepoint.
     */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO inventory.stock_balance (warehouse_id, product_id, batch_id)
            VALUES (:warehouseId, :productId, :batchId)
            ON CONFLICT DO NOTHING
            """)
    void insertIfAbsent(@Param("warehouseId") UUID warehouseId,
                        @Param("productId") UUID productId,
                        @Param("batchId") UUID batchId);

    Optional<StockBalance> findByWarehouseIdAndProductIdAndBatchId(
            UUID warehouseId, UUID productId, UUID batchId);

    List<StockBalance> findByWarehouseIdAndProductId(UUID warehouseId, UUID productId);

    /**
     * A projection, not {@code List<StockBalance>} — deliberately. {@code ReservationServiceImpl}
     * uses this to decide which candidate batches are even worth locking, <strong>before</strong>
     * {@link #findForUpdate}; loading full entities here first would put them in the persistence
     * context unlocked, and if a concurrent writer committed a change to one between this read and
     * the later {@code FOR UPDATE} read, Hibernate throws {@code ObjectOptimisticLockingFailureException}
     * on the version mismatch instead of the lock simply doing its job — reproduced live fixing
     * this exact bug during the plan 11 module-auditor pass. A scalar projection never enters the
     * persistence context, so there is nothing to conflict with.
     */
    @Query("select b.batchId from StockBalance b "
            + "where b.warehouseId = :warehouseId and b.productId = :productId")
    List<UUID> findBatchIdsByWarehouseIdAndProductId(@Param("warehouseId") UUID warehouseId,
                                                     @Param("productId") UUID productId);
}
