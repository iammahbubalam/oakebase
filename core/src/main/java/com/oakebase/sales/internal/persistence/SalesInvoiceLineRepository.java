package com.oakebase.sales.internal.persistence;

import com.oakebase.sales.internal.domain.SalesInvoiceLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Module-private. */
public interface SalesInvoiceLineRepository extends JpaRepository<SalesInvoiceLine, UUID> {

    /** Backs the {@code INVOICE_EXCEEDS_DELIVERY} check: {@code [deliveryLineId, billed quantity]}
     *  rows, one per line billed at least once — a line never billed has no row. Mirrors
     *  {@code SupplierInvoiceLineRepository.sumQuantityByGoodsReceiptLineId}'s reasoning and index,
     *  for every line of an invoice in one query. Called only after
     *  {@code DeliveryLineRepository.findForUpdate} has locked the referenced lines, so these sums
     *  can never race a concurrent invoice. */
    @Query("select l.deliveryLineId, sum(l.quantity) from SalesInvoiceLine l "
            + "where l.deliveryLineId in :deliveryLineIds group by l.deliveryLineId")
    List<Object[]> sumQuantityByDeliveryLineIds(Collection<UUID> deliveryLineIds);

    /** Whether any of {@code deliveryLineIds} has been billed at all. */
    boolean existsByDeliveryLineIdIn(Collection<UUID> deliveryLineIds);
}
