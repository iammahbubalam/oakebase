package com.oakebase.accounting;

import com.oakebase.accounting.internal.domain.PaymentAllocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Aggregate invariants for {@code PaymentAllocation}, no database. */
@DisplayName("payment allocation aggregate")
class PaymentAllocationRulesTest {

    @Test
    @DisplayName("a payment cannot settle itself")
    void cannotSettleItself() {
        UUID entryId = UUID.randomUUID();
        assertThatThrownBy(() -> PaymentAllocation.allocate(entryId, entryId, new BigDecimal("100"),
                UUID.randomUUID()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("amount must be positive")
    void amountMustBePositive() {
        UUID payment = UUID.randomUUID();
        UUID invoice = UUID.randomUUID();
        UUID actor = UUID.randomUUID();

        assertThatThrownBy(() -> PaymentAllocation.allocate(payment, invoice, BigDecimal.ZERO, actor))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PaymentAllocation.allocate(payment, invoice, new BigDecimal("-1"), actor))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PaymentAllocation.allocate(payment, invoice, null, actor))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a valid allocation carries every field, and an allocatedAt only once persisted")
    void validAllocationCarriesEveryField() {
        UUID payment = UUID.randomUUID();
        UUID invoice = UUID.randomUUID();
        UUID actor = UUID.randomUUID();

        PaymentAllocation allocation = PaymentAllocation.allocate(payment, invoice,
                new BigDecimal("250.5000"), actor);

        assertThat(allocation.getPaymentJournalEntryId()).isEqualTo(payment);
        assertThat(allocation.getInvoiceJournalEntryId()).isEqualTo(invoice);
        assertThat(allocation.getAmount()).isEqualByComparingTo("250.5000");
        assertThat(allocation.getAllocatedBy()).isEqualTo(actor);
        // @CreationTimestamp only fires on persist — nothing before a real INSERT sets this.
        assertThat(allocation.getAllocatedAt()).isNull();
    }
}
