package com.oakebase.accounting.api.command;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/**
 * One line of a {@link JournalCommand}. Exactly one of {@code debit}/{@code credit} is non-zero;
 * {@code null} on either is read as zero. At most one of {@code customerId}/{@code supplierId} —
 * that tag against a control account is what forms the AR/AP subledger (spec §9.5).
 *
 * <p>{@code projectId} and {@code dimensions} are reserved analysis tags — no module reads them
 * yet; {@code dimensions} is a free key/value bag passed straight through to the
 * {@code dimensions jsonb} column so a new way to slice reports never needs a ledger migration.
 * Where and who (location, org unit) are not per line: they are the command's, stamped on every line.
 *
 * <p>{@code determinationRuleId} is the posting rule that chose {@code accountId}, or {@code null} when none did (core plan
 * 43, X1c): stamped on the line so it can say, forever, why it posted where it did (rule 19).
 *
 * <p>{@code dueOn} is when a receivable or payable line falls due - one line per instalment (core plan 43, X3e). Only a line
 * that names a customer or a supplier may carry one.
 */
public record JournalLineCommand(
        UUID accountId,
        BigDecimal debit,
        BigDecimal credit,
        UUID customerId,
        UUID supplierId,
        UUID projectId,
        Map<String, Object> dimensions,
        String description,
        UUID determinationRuleId,
        LocalDate dueOn) {

    /** A line with a determination rule and no due date - the shape every posting but the receivable / payable ones uses. */
    public JournalLineCommand(UUID accountId, BigDecimal debit, BigDecimal credit, UUID customerId, UUID supplierId,
                              UUID projectId, Map<String, Object> dimensions, String description, UUID determinationRuleId) {
        this(accountId, debit, credit, customerId, supplierId, projectId, dimensions, description, determinationRuleId, null);
    }

    /** A line whose account no posting rule chose - the account mapped to the role, or one named by hand. */
    public JournalLineCommand(UUID accountId, BigDecimal debit, BigDecimal credit, UUID customerId, UUID supplierId,
                              UUID projectId, Map<String, Object> dimensions, String description) {
        this(accountId, debit, credit, customerId, supplierId, projectId, dimensions, description, null);
    }

    /** The same line, stamped with the posting rule that chose its account (core plan 43, X1c). */
    public JournalLineCommand chosenBy(UUID postingRuleId) {
        return new JournalLineCommand(accountId, debit, credit, customerId, supplierId, projectId, dimensions, description,
                postingRuleId, dueOn);
    }

    /** The same line, falling due on that day (core plan 43, X3e). */
    public JournalLineCommand fallingDueOn(LocalDate day) {
        return new JournalLineCommand(accountId, debit, credit, customerId, supplierId, projectId, dimensions, description,
                determinationRuleId, day);
    }
}
