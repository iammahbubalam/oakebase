package com.oakebase.sales.internal.persistence;

import com.oakebase.sales.internal.domain.Delivery;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Module-private. */
public interface DeliveryRepository extends JpaRepository<Delivery, UUID> {

    boolean existsByReversalOfId(UUID reversalOfId);

    /** Billing facts for every delivery in {@code ids}, one row each — see
     *  {@link DeliveryBillingFacts}. Mirrors {@code GoodsReceiptRepository.findSupplierIdById}'s
     *  customer check, batched. */
    @Query("select new com.oakebase.sales.internal.persistence.DeliveryBillingFacts("
            + "d.id, d.customerId, d.warehouseId, d.reversalOfId) from Delivery d where d.id in :ids")
    List<DeliveryBillingFacts> findBillingFacts(Collection<UUID> ids);

    /** Which of {@code ids} have been reversed — the originals, as opposed to
     *  {@link DeliveryBillingFacts#reversalOfId}, which marks the mirrors. Neither half of a
     *  reversal pair may be billed. */
    @Query("select d.reversalOfId from Delivery d where d.reversalOfId in :ids")
    Set<UUID> findReversedAmong(Collection<UUID> ids);

    /** A page's documents with their lines in one query — the list endpoint's second step (core plan 18e). */
    @Query("select distinct d from Delivery d left join fetch d.lines where d.id in :ids")
    List<Delivery> findAllWithLinesByIdIn(Collection<UUID> ids);
}
