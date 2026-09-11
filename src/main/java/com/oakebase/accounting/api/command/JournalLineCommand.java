package com.oakebase.accounting.api.command;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * One line of a {@link JournalCommand}. Exactly one of {@code debit}/{@code credit} is non-zero;
 * {@code null} on either is read as zero. At most one of {@code customerId}/{@code supplierId} —
 * that tag against a control account is what forms the AR/AP subledger (spec §9.5).
 *
 * <p>{@code projectId}, {@code costCenterId} and {@code dimensions} are reserved analysis tags —
 * no module reads them yet; {@code dimensions} is a free key/value bag passed straight through to
 * the {@code dimensions jsonb} column so a new way to slice reports never needs a ledger
 * migration.
 */
public record JournalLineCommand(
        UUID accountId,
        BigDecimal debit,
        BigDecimal credit,
        UUID customerId,
        UUID supplierId,
        UUID projectId,
        UUID costCenterId,
        Map<String, Object> dimensions,
        String description) {
}
