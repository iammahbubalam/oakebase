package com.oakebase.inventory.api.command;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * What {@link ReservationService#consume} needs beyond the reservation's own id — a delivery's
 * business date and its own document identity (rule 9: {@code occurred_at} is when it happened in
 * the business, never defaulted from the reservation's own, unrelated source document). Plan 11's
 * design review: the first draft's bare {@code consume(UUID)} could only stamp the ISSUE with
 * {@code now()} and the sales order's id, which risks splitting COGS into the wrong fiscal month
 * and makes two deliveries against one order indistinguishable in the ledger.
 *
 * @param quantity {@code null} means "all of what this reservation still holds." Less than that
 *                 leaves the reservation {@code ACTIVE} with the true remainder.
 */
public record ConsumeReservationCommand(
        BigDecimal quantity,
        String sourceDocType,
        UUID sourceDocId,
        Instant occurredAt) {

    public ConsumeReservationCommand {
        Objects.requireNonNull(sourceDocType, "sourceDocType");
        Objects.requireNonNull(sourceDocId, "sourceDocId");
        if (quantity != null && quantity.signum() <= 0) {
            throw new IllegalArgumentException("quantity must be positive when given");
        }
    }
}
