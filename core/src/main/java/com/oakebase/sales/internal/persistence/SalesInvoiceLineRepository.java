package com.oakebase.sales.internal.persistence;

import com.oakebase.sales.internal.domain.SalesInvoiceLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.UUID;

/** Module-private. */
public interface SalesInvoiceLineRepository extends JpaRepository<SalesInvoiceLine, UUID> {

    /** Backs the {@code INVOICE_EXCEEDS_DELIVERY} check — mirrors
     *  {@code SupplierInvoiceLineRepository.sumQuantityByGoodsReceiptLineId}'s exact reasoning and
     *  index shape. Called only after {@code DeliveryLineRepository.findForUpdate} has locked the
     *  referenced line, so this sum can never race a concurrent invoice. */
    @Query("select coalesce(sum(l.quantity), 0) from SalesInvoiceLine l "
            + "where l.deliveryLineId = :deliveryLineId")
    BigDecimal sumQuantityByDeliveryLineId(UUID deliveryLineId);
}
