package com.oakebase.purchasing.internal.persistence;

import com.oakebase.purchasing.internal.domain.PurchaseOrder;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Module-private.
 *
 * <p>The list endpoint is keyset-paginated on {@code (occurred_at, id)}, both descending — the same
 * shape {@code InventoryService.movements} already uses for the identical reason: {@code occurred_at}
 * is a caller-supplied business time (rule 9), not insertion order, so a backdated purchase order
 * must page in its business position. Getting a page of ids and then fetch-joining lines by id is
 * two queries, not one, on purpose: a JPA query that combines a collection fetch join with a
 * {@code LIMIT} applies the limit to the joined rows, not the distinct root entities, silently
 * truncating or duplicating whichever page happens to land on an order with more than one line —
 * a documented Hibernate pitfall, not a hypothetical one.
 */
public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder, UUID> {

    /** Second half of the two-query page: the actual rows, lines fetch-joined, for exactly the ids
     *  the id-page query chose. {@code distinct} because the join multiplies rows by line count; the
     *  entity's own {@code @OrderBy("lineNo ASC")} keeps each order's own lines in order regardless
     *  of this query's row order — the caller re-sorts the root entities against the id page. */
    @Query("select distinct o from PurchaseOrder o left join fetch o.lines where o.id in :ids")
    List<PurchaseOrder> findAllWithLinesByIdIn(List<UUID> ids);

    /**
     * {@code SELECT ... FOR UPDATE} on the PO row itself — proven necessary during plan 12's design
     * review: without it, two concurrent {@code GoodsReceipt}s (or a receipt racing a cancel) each
     * read the same stale {@code received_quantity}/{@code status} and both succeed, silently
     * defeating the zero-tolerance over-receipt rule (140 received against a 100-unit order,
     * measured live, with the trial balance still balancing throughout). Locking this one row,
     * once, per operation removes the need for any per-line lock ordering — the deadlock plan 12's
     * first draft also proved live (two GRNs naming the same two lines in opposite order) is closed
     * the same way {@code stock_balance}'s hot-row lock already closes the identical class of bug
     * elsewhere in this codebase.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from PurchaseOrder o where o.id = :id")
    Optional<PurchaseOrder> findForUpdate(UUID id);
}
