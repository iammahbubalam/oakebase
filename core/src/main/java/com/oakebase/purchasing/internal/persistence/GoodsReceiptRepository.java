package com.oakebase.purchasing.internal.persistence;

import com.oakebase.purchasing.internal.domain.GoodsReceipt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Module-private. */
public interface GoodsReceiptRepository extends JpaRepository<GoodsReceipt, UUID> {

    boolean existsByReversalOfId(UUID reversalOfId);

    /** {@code SupplierInvoiceService} confirms a GRN line it's about to bill belongs to a receipt
     *  from the same supplier as the invoice — since a supplier row is itself organization-scoped
     *  (validated at every write), a supplier match here transitively proves an organization match
     *  too, so no separate organization lookup is needed. */
    @Query("select r.supplierId from GoodsReceipt r where r.id = :id")
    Optional<UUID> findSupplierIdById(UUID id);

    /** Which of {@code ids} have been reversed (the ids a reversal points at) — a reversed receipt
     *  and its reversal can never be billed (core plan 21f). */
    @Query("select r.reversalOfId from GoodsReceipt r where r.reversalOfId in :ids")
    Set<UUID> findReversedAmong(Collection<UUID> ids);

    /** A page's documents with their lines in one query — the list endpoint's second step (core plan 18e). */
    @Query("select distinct d from GoodsReceipt d left join fetch d.lines where d.id in :ids")
    List<GoodsReceipt> findAllWithLinesByIdIn(Collection<UUID> ids);
}
