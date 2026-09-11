package com.oakebase.accounting.api.view;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/** One line of a posted journal entry, as seen from outside the module. */
public record JournalLineView(
        UUID id,
        int lineNo,
        UUID accountId,
        BigDecimal debit,
        BigDecimal credit,
        String currencyCode,
        /** Set on a line against the AR control account — the receivable for this customer. */
        UUID customerId,
        /** Set on a line against the AP control account — the payable for this supplier. */
        UUID supplierId,
        UUID projectId,
        UUID costCenterId,
        Map<String, Object> dimensions,
        String description) {
}
