package com.oakebase.purchasing.internal.persistence;

import com.oakebase.purchasing.internal.domain.GoodsReceiptLine;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface GoodsReceiptLineRepository extends JpaRepository<GoodsReceiptLine, UUID> {

    /**
     * {@code SELECT ... FOR UPDATE} — proven necessary during plan 12's design review: without it,
     * two concurrent {@code SupplierInvoice}s each billing the full quantity of the same GRN line
     * both succeed, double-billing it with no constraint catching it (every journal entry involved
     * still balances). Locked, sorted by id, before {@code SupplierInvoiceLineRepository}'s
     * running-total sum is read, when an invoice touches more than one GRN line.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from GoodsReceiptLine l where l.id = :id")
    Optional<GoodsReceiptLine> findForUpdate(UUID id);
}
