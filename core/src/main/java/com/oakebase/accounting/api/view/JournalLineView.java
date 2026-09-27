package com.oakebase.accounting.api.view;

import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/** One line of a posted journal entry, as seen from outside the module. */
public record JournalLineView(
        UUID id,
        int lineNo,
        UUID accountId,
        Code accountCode,
        String accountName,
        BigDecimal debit,
        BigDecimal credit,
        String currencyCode,
        /* Set on a line against the AR control account — the receivable for this customer. */
        @Nullable UUID customerId,
        /* Set on a line against the AP control account — the payable for this supplier. */
        @Nullable UUID supplierId,
        @Nullable UUID projectId,
        @Nullable UUID costCenterId,
        Map<String, Object> dimensions,
        @Nullable String description) {
}
