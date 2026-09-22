package com.oakebase.sales.internal.persistence;

import com.oakebase.sales.internal.domain.Delivery;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface DeliveryRepository extends JpaRepository<Delivery, UUID> {

    boolean existsByReversalOfId(UUID reversalOfId);

    /** {@code SalesInvoiceService} confirms a delivery line it's about to bill belongs to a
     *  delivery for the same customer as the invoice — mirrors
     *  {@code GoodsReceiptRepository.findSupplierIdById}'s exact reasoning. */
    @Query("select d.customerId from Delivery d where d.id = :id")
    Optional<UUID> findCustomerIdById(UUID id);

    /** {@code SalesInvoiceService} authorizes {@code SALES.SELL} at every distinct warehouse the
     *  delivery lines it's about to bill came from — {@code SELL} is warehouse-scoped, and an
     *  invoice can consolidate deliveries across more than one order/warehouse for one customer
     *  (plan 14). */
    @Query("select d.warehouseId from Delivery d where d.id = :id")
    Optional<UUID> findWarehouseIdById(UUID id);

    /**
     * {@code SalesInvoiceService} confirms a delivery line it's about to bill isn't itself a
     * reversal mirror — {@code null} means it's a genuine delivery, non-null names the original it
     * reverses. Empty only if {@code id} doesn't exist (the caller already confirmed it does, via
     * {@code findForUpdate} on the line).
     */
    @Query("select d.reversalOfId from Delivery d where d.id = :id")
    Optional<UUID> findReversalOfIdById(UUID id);
}
