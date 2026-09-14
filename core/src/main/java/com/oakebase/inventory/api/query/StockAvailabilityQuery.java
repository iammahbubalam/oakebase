package com.oakebase.inventory.api.query;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * What {@code purchasing}/{@code sales} ask before confirming an order.
 *
 * <p><strong>{@code batchId} addresses exactly one balance row.</strong> A concrete id is that
 * batch's row; {@code null} is the single row an untracked product has (the nil-uuid sentinel,
 * which never crosses this boundary). {@code null} is <em>not</em> "sum across all batches of a
 * tracked product" — {@link #availableAcrossBatches} is that, a genuinely different query. Calling
 * {@link #onHand} with {@code batchId == null} for a batch-tracked product returns {@code 0}.
 */
public interface StockAvailabilityQuery {

    /** Zero for a warehouse/product/batch combination with no balance row at all — never an error. */
    BigDecimal onHand(UUID warehouseId, UUID productId, UUID batchId);

    /** On-hand minus reserved. */
    BigDecimal available(UUID warehouseId, UUID productId, UUID batchId);

    /**
     * Sum of {@link #available} across every {@code ACTIVE} batch of a batch-tracked product, or
     * the single nil-sentinel row for an untracked one — what a sales availability check actually
     * needs (plan 09's "Out of scope," built in plan 11 once reservations exist to make "available"
     * mean something other than "on hand").
     */
    BigDecimal availableAcrossBatches(UUID warehouseId, UUID productId);
}
