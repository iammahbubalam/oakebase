package com.oakebase.accounting.internal.persistence;

import com.oakebase.accounting.internal.domain.PaymentAllocation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface PaymentAllocationRepository extends JpaRepository<PaymentAllocation, UUID> {

    /** Everything already settled against one invoice entry — what {@link
     *  com.oakebase.accounting.internal.service.AllocationServiceImpl} subtracts from
     *  the entry's original AP credit to get what it still owes. */
    @Query("select coalesce(sum(a.amount), 0) from PaymentAllocation a where a.invoiceJournalEntryId = :invoiceJournalEntryId")
    BigDecimal sumAllocatedTo(UUID invoiceJournalEntryId);

    /** Traceability: which payments contributed to this invoice, oldest first. */
    List<PaymentAllocation> findByInvoiceJournalEntryIdOrderByAllocatedAtAsc(UUID invoiceJournalEntryId);

    /** The one invoice a given payment settled — a payment only ever targets one (plan 13), so this
     *  is never more than a single row. */
    Optional<PaymentAllocation> findByPaymentJournalEntryId(UUID paymentJournalEntryId);

    /** The reversal guard's own check — {@code entryId} passed for both parameters, since an entry
     *  must not be reversible whether it was the payment side or the invoice side of an allocation. */
    boolean existsByPaymentJournalEntryIdOrInvoiceJournalEntryId(UUID paymentJournalEntryId,
                                                                 UUID invoiceJournalEntryId);
}
