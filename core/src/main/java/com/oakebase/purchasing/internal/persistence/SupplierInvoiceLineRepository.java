package com.oakebase.purchasing.internal.persistence;

import com.oakebase.purchasing.internal.domain.SupplierInvoiceLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.List;
import java.util.Collection;
import java.util.UUID;

/** Module-private. */
public interface SupplierInvoiceLineRepository extends JpaRepository<SupplierInvoiceLine, UUID> {

    /** Backs the {@code INVOICE_EXCEEDS_RECEIPT} check — indexed by
     *  {@code supplier_invoice_line_grn_line_idx}, measured (design review) at 2 buffers / 0.036 ms
     *  even at 72,810 rows. Called only after {@code GoodsReceiptLineRepository.findForUpdate} has
     *  locked the referenced line, so this sum can never race a concurrent invoice. */
    @Query("select coalesce(sum(l.quantity), 0) from SupplierInvoiceLine l "
            + "where l.goodsReceiptLineId = :goodsReceiptLineId")
    BigDecimal sumQuantityByGoodsReceiptLineId(UUID goodsReceiptLineId);

    /** {@code [goodsReceiptLineId, billed quantity]} per line billed at least once, for a whole page
     *  of receipts at once (core plan 21f). Read-only display; the over-billing check above stays
     *  the one that runs under the line lock. */
    @Query("select l.goodsReceiptLineId, sum(l.quantity) from SupplierInvoiceLine l "
            + "where l.goodsReceiptLineId in :ids group by l.goodsReceiptLineId")
    List<Object[]> sumQuantityByGoodsReceiptLineIds(Collection<UUID> ids);
}
