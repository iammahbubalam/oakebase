package com.oakebase.purchasing.internal.persistence;

import com.oakebase.purchasing.api.type.PurchaseOrderStatus;
import com.oakebase.purchasing.internal.domain.PurchaseOrder;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder, UUID> {

    boolean existsByOrganizationIdAndPoNo(UUID organizationId, String poNo);

    @Query("select o.organizationId from PurchaseOrder o where o.id = :id")
    Optional<UUID> findOrganizationIdById(UUID id);

    /** Backs {@code GET /purchase-orders?organizationId=} with no status filter —
     *  {@code purchase_order_org_occurred_idx}. */
    List<PurchaseOrder> findByOrganizationIdOrderByOccurredAtDesc(UUID organizationId);

    /** Backs the same endpoint WITH a status filter — {@code purchase_order_org_status_occurred_idx}.
     *  Two indexes/two methods, not one, for the identical reason plan 11 already learned for
     *  {@code stock_reservation}'s optional-filter shape: a single (org, status) index seq-scans
     *  the dominant status value at realistic volume. */
    List<PurchaseOrder> findByOrganizationIdAndStatusOrderByOccurredAtDesc(
            UUID organizationId, PurchaseOrderStatus status);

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
