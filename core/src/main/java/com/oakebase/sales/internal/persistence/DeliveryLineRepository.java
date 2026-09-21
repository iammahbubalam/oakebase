package com.oakebase.sales.internal.persistence;

import com.oakebase.sales.internal.domain.DeliveryLine;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface DeliveryLineRepository extends JpaRepository<DeliveryLine, UUID> {

    /**
     * {@code SELECT ... FOR UPDATE} — mirrors {@code GoodsReceiptLineRepository.findForUpdate}'s
     * exact reasoning: without it, two concurrent {@code SalesInvoice}s each billing the full
     * quantity of the same delivery line both succeed, double-billing it with no constraint
     * catching it. Locked, sorted by id, before {@code SalesInvoiceLineRepository}'s running-total
     * sum is read, when an invoice touches more than one delivery line.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from DeliveryLine l where l.id = :id")
    Optional<DeliveryLine> findForUpdate(UUID id);
}
