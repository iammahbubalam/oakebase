package com.oakebase.accounting.internal.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/**
 * A journal line with its account already resolved — what {@code PostingServiceImpl} hands to
 * {@link JournalEntry#post}. The aggregate needs the {@link LedgerAccount} itself (not just an id)
 * to check {@code isPostable} and same-organization; the service does the loading so the aggregate
 * stays free of a repository.
 */
public record PostingLine(
        LedgerAccount account,
        BigDecimal debit,
        BigDecimal credit,
        UUID customerId,
        UUID supplierId,
        UUID projectId,
        UUID locationId,
        UUID orgUnitId,
        Map<String, Object> dimensions,
        String description,
        UUID determinationRuleId,
        LocalDate dueOn) {

    public PostingLine(LedgerAccount account, BigDecimal debit, BigDecimal credit, UUID customerId, UUID supplierId,
                       UUID projectId, UUID locationId, UUID orgUnitId, Map<String, Object> dimensions, String description,
                       UUID determinationRuleId) {
        this(account, debit, credit, customerId, supplierId, projectId, locationId, orgUnitId, dimensions, description,
                determinationRuleId, null);
    }

    public PostingLine(LedgerAccount account, BigDecimal debit, BigDecimal credit, UUID customerId, UUID supplierId,
                       UUID projectId, UUID locationId, UUID orgUnitId, Map<String, Object> dimensions, String description) {
        this(account, debit, credit, customerId, supplierId, projectId, locationId, orgUnitId, dimensions, description, null, null);
    }
}
