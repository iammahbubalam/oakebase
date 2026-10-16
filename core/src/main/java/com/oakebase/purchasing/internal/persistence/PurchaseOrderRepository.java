package com.oakebase.purchasing.internal.persistence;

import com.oakebase.purchasing.api.type.PurchaseOrderStatus;
import com.oakebase.purchasing.internal.domain.PurchaseOrder;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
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

    /**
     * Page of ids only, no fetch join — {@code purchase_order_org_occurred_idx}. {@code cursorOccurredAt}/
     * {@code cursorId} are never {@code null} — the service substitutes {@code Instant.MAX}/the max
     * UUID for "from the start" rather than checking {@code is null} in this query. Postgres cannot
     * infer a bind parameter's type from a bare {@code ? is null} with nothing else to anchor it
     * to (confirmed live: "could not determine data type of parameter"), and a native-SQL
     * {@code CAST(? AS timestamptz)} — the fix {@code InventoryService.movements} uses for the
     * identical shape — is not portable JPQL. A sentinel that can never equal a real business
     * timestamp avoids the location entirely. Ordered so the caller's own re-sort of the fetch-joined
     * result (id lookup does not preserve order) has something to re-sort by.
     */
    @Query("""
            select o.id, o.occurredAt from PurchaseOrder o
            where o.organizationId = :organizationId
              and (o.occurredAt < :cursorOccurredAt
                   or (o.occurredAt = :cursorOccurredAt and o.id < :cursorId))
            order by o.occurredAt desc, o.id desc
            """)
    List<Object[]> findIdPageByOrganizationId(UUID organizationId, Instant cursorOccurredAt,
                                             UUID cursorId, Limit limit);

    /** Backs the same endpoint WITH a status filter — {@code purchase_order_org_status_occurred_idx}.
     *  Two indexes/two methods, not one, for the identical reason plan 11 already learned for
     *  {@code stock_reservation}'s optional-filter shape: a single (org, status) index seq-scans
     *  the dominant status value at realistic volume. Same sentinel-cursor reasoning as above. */
    @Query("""
            select o.id, o.occurredAt from PurchaseOrder o
            where o.organizationId = :organizationId and o.status = :status
              and (o.occurredAt < :cursorOccurredAt
                   or (o.occurredAt = :cursorOccurredAt and o.id < :cursorId))
            order by o.occurredAt desc, o.id desc
            """)
    List<Object[]> findIdPageByOrganizationIdAndStatus(UUID organizationId, PurchaseOrderStatus status,
                                                       Instant cursorOccurredAt, UUID cursorId,
                                                       Limit limit);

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
