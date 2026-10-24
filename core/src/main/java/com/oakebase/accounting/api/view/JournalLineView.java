package com.oakebase.accounting.api.view;

import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.LocalDate;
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
        /* The place the business happened, as stamped when the line was posted. */
        @Nullable UUID locationId,
        /* The org unit that answered for it when the line was posted. */
        @Nullable UUID orgUnitId,
        Map<String, Object> dimensions,
        @Nullable String description,
        /* The posting rule that chose this line's account; null when the account mapped to the role was used (core plan 43, X1c). */
        @Nullable UUID determinationRuleId,
        /* When a receivable or payable line falls due (one line per instalment); null when nothing says (core plan 43, X3e). */
        @Nullable LocalDate dueOn) {
}
