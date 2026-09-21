package com.oakebase.sales.internal.persistence;

import com.oakebase.sales.api.type.SalesOrderStatus;
import com.oakebase.sales.internal.domain.SalesOrder;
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
     * {@code SELECT ... FOR UPDATE} on the order row itself — {@code PurchaseOrderRepository}'s own
     * proven-necessary reasoning: without it, two concurrent {@code Delivery}s (or a delivery racing
     * a cancel) each read the same stale {@code deliveredQuantity}/{@code status} and both succeed,
     * defeating the zero-tolerance over-delivery rule.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from SalesOrder o where o.id = :id")
    Optional<SalesOrder> findForUpdate(UUID id);
}
