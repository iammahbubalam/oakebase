package com.oakebase.accounting.internal.web.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * One line of a manual journal entry. Send a debit or a credit; the other may be omitted or 0.
 * Balance, debit-xor-credit and one-partner-per-line are the aggregate's to enforce — this level
 * only rejects negatives and over-precise amounts.
 */
public record JournalLineRequest(
        @NotNull UUID accountId,
        @PositiveOrZero @Digits(integer = 15, fraction = 4) BigDecimal debit,
        @PositiveOrZero @Digits(integer = 15, fraction = 4) BigDecimal credit,
        UUID customerId,
        UUID supplierId,
        UUID projectId,
        UUID costCenterId,
        Map<String, Object> dimensions,
        @Size(max = 500) String description) {
}
