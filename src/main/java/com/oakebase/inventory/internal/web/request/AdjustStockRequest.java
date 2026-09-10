package com.oakebase.inventory.internal.web.request;

import com.oakebase.inventory.api.type.AdjustmentReason;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Passed straight through to {@code AdjustStockCommand} — {@code occurredAt} is <em>not</em>
 * defaulted here, so a client's retry produces the byte-identical request the idempotency guard
 * hashes; the service stamps "now" when it is absent.
 *
 * @param quantity  signed — positive posts ADJUSTMENT_IN, negative posts ADJUSTMENT_OUT. Never
 *                   zero (rejected by the aggregate as a 400).
 * @param unitCost  required always, used only when {@code quantity} is positive. Send any value
 *                   (0 is fine) for a negative quantity — an issue is valued at the current moving
 *                   average, and this field is disregarded for it.
 * @param reasonCode required, and must belong to the direction {@code quantity}'s sign implies.
 */
public record AdjustStockRequest(
        @NotNull UUID warehouseId,
        @NotNull UUID productId,
        UUID batchId,
        @NotNull BigDecimal quantity,
        @NotNull BigDecimal unitCost,
        @NotNull AdjustmentReason reasonCode,
        @Size(max = 500) String reasonDetail,
        Instant occurredAt) {
}
