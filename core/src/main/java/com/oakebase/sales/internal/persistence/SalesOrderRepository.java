package com.oakebase.sales.internal.persistence;

import com.oakebase.sales.api.type.SalesOrderStatus;
import com.oakebase.sales.internal.domain.DeliveryLine;
import com.oakebase.sales.internal.domain.SalesInvoiceLine;
import com.oakebase.sales.internal.domain.SalesOrder;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Module-private. Mirrors {@code purchasing.PurchaseOrderRepository} exactly — same keyset
 * pagination shape, same two-query id-then-fetch-join pattern, same row lock reasoning.
 */
public interface SalesOrderRepository extends JpaRepository<SalesOrder, UUID> {

    @Query("""
            select o.id, o.occurredAt from SalesOrder o
            where o.organizationId = :organizationId
              and (o.occurredAt < :cursorOccurredAt
                   or (o.occurredAt = :cursorOccurredAt and o.id < :cursorId))
            order by o.occurredAt desc, o.id desc
            """)
    List<Object[]> findIdPageByOrganizationId(UUID organizationId, Instant cursorOccurredAt,
                                             UUID cursorId, Limit limit);

    @Query("""
            select o.id, o.occurredAt from SalesOrder o
            where o.organizationId = :organizationId and o.status = :status
              and (o.occurredAt < :cursorOccurredAt
                   or (o.occurredAt = :cursorOccurredAt and o.id < :cursorId))
            order by o.occurredAt desc, o.id desc
            """)
    List<Object[]> findIdPageByOrganizationIdAndStatus(UUID organizationId, SalesOrderStatus status,
                                                       Instant cursorOccurredAt, UUID cursorId,
                                                       Limit limit);

    @Query("select distinct o from SalesOrder o left join fetch o.lines where o.id in :ids")
    List<SalesOrder> findAllWithLinesByIdIn(List<UUID> ids);

    /**
     * The ordered value of every other {@code CONFIRMED}/{@code PARTIALLY_DELIVERED}/
     * {@code DELIVERED} order this customer already holds — paired with {@link
     * #sumInvoicedValueForOtherOrders}, {@code ordered - invoiced} is what that order still commits
     * this customer to that has not yet reached posted AR. Closes two module-auditor findings, live:
     * first, two 700 orders both confirming against a 1000 limit, since {@link
     * com.oakebase.accounting.api.query.CustomerExposureQuery#outstandingReceivable}
     * only ever sees <em>posted</em> AR, never a confirmed-but-unbilled order; second, an order fully
     * delivered but not yet invoiced was invisible to the original version of this query (it only
     * ever compared against {@code deliveredQuantity}, and {@code DELIVERED} was not in the status
     * list at all) — a customer could hold unlimited delivered-but-unbilled goods against any limit.
     * {@code excludeOrderId} is the order currently being confirmed — its own commitment is added
     * separately, by the caller, from {@code order.total()}.
     */
    @Query("""
            select coalesce(sum(l.orderedQuantity * l.unitPrice), 0)
            from SalesOrder o join o.lines l
            where o.customerId = :customerId and o.id <> :excludeOrderId
              and o.status in :statuses
            """)
    BigDecimal sumOrderedValueForOtherOrders(UUID customerId, UUID excludeOrderId,
                                             List<SalesOrderStatus> statuses);

    /** The other half of {@link #sumOrderedValueForOtherOrders} — what has actually been billed
     *  against those same orders so far, via each order's delivery lines' invoice lines. {@code
     *  SalesInvoiceLine.deliveryLineId} and {@code DeliveryLine.salesOrderId} are both plain
     *  {@code uuid} columns, not JPA associations (within-module, so this is an ordinary equality
     *  join rather than a cross-module FK), so this JPQL joins the three entities by id equality. */
    @Query("""
            select coalesce(sum(il.quantity * il.unitPrice), 0)
            from SalesInvoiceLine il, DeliveryLine dl, SalesOrder o
            where il.deliveryLineId = dl.id and dl.salesOrderId = o.id
              and o.customerId = :customerId and o.id <> :excludeOrderId
              and o.status in :statuses
            """)
    BigDecimal sumInvoicedValueForOtherOrders(UUID customerId, UUID excludeOrderId,
                                              List<SalesOrderStatus> statuses);

    /**
     * {@code SELECT ... FOR UPDATE} on the order row itself — {@code PurchaseOrderRepository}'s own
     * proven-necessary reasoning: without it, two concurrent {@code Delivery}s (or a delivery racing
     * a cancel) each read the same stale {@code deliveredQuantity}/{@code status} and both succeed,
     * defeating the zero-tolerance over-delivery rule.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from SalesOrder o where o.id = :id")
    Optional<SalesOrder> findForUpdate(UUID id);
}
