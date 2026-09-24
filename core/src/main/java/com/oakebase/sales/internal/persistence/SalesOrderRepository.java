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
import java.time.LocalDate;
import java.util.Collection;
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
     * One row per line of this customer's other open orders — {@code SalesOrderService
     * #requireWithinCreditLimit} turns this into a dollar figure itself, per line, at that line's
     * own {@code unitPrice}, rather than this query summing two dollar totals (each potentially at a
     * <em>different</em> price) and subtracting them. An earlier version did exactly that — summed
     * {@code ordered value} and {@code invoiced value} as two separate totals, at whatever price each
     * side's own rows carried — and invoicing a line above its order price made the subtraction go
     * negative, quietly cancelling real posted AR out of the check (module-auditor, third pass,
     * live). Row shape: {@code [status, orderedQuantity, deliveredQuantity, enteredQuantity,
     * enteredUnitPrice, invoicedQty]} — priced by {@code SalesOrderLine.quotedAmount} (plan 15).
     *
     * <p>The correlated subquery joins {@code SalesInvoiceLine.deliveryLineId -> DeliveryLine.id ->
     * DeliveryLine.salesOrderLineId -> SalesOrderLine.id} — both {@code delivery_line.sales_order_line_id}
     * and {@code sales_invoice_line.delivery_line_id} carry a real btree index (V14), unlike the
     * earlier version's join through {@code delivery_line.sales_order_id}, which carried none and
     * forced a sequential scan of the whole table under real data volume (definition-of-done-auditor,
     * third pass, live: {@code EXPLAIN ANALYZE} at 100k rows). {@code excludeOrderId} is the order
     * currently being confirmed — its own commitment is added separately, by the caller, from
     * {@code order.total()}.
     */
    @Query("""
            select o.status, l.orderedQuantity, l.deliveredQuantity, l.enteredQuantity, l.enteredUnitPrice,
                   coalesce((select sum(il.quantity) from SalesInvoiceLine il, DeliveryLine dl
                             where il.deliveryLineId = dl.id and dl.salesOrderLineId = l.id), 0)
            from SalesOrder o join o.lines l
            where o.customerId = :customerId and o.id <> :excludeOrderId
              and o.status in :statuses
            """)
    List<Object[]> findLineExposureRowsForOtherOrders(UUID customerId, UUID excludeOrderId,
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

    /** The live (not cancelled) orders prepared from these templates for one delivery date — at
     *  most one each, by {@code sales_order_template_date_unique}, which also serves this lookup. */
    @Query("""
            select o from SalesOrder o
            where o.sourceTemplateId in :templateIds and o.scheduledFor = :scheduledFor
              and o.status <> com.oakebase.sales.api.type.SalesOrderStatus.CANCELLED
            """)
    List<SalesOrder> findLiveScheduled(Collection<UUID> templateIds, LocalDate scheduledFor);
}
