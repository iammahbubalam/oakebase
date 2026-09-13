package com.oakebase.inventory.api.query;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * What {@code purchasing}/{@code sales} ask before confirming an order. Kept minimal — reservations
 * do not exist until the next inventory plan, so {@link #available} is on-hand only for now; it
 * grows to subtract {@code quantity_reserved} the day that column starts being written.
 *
 * <p><strong>{@code batchId} addresses exactly one balance row.</strong> A concrete id is that
 * batch's row; {@code null} is the single row an untracked product has (the nil-uuid sentinel,
 * which never crosses this boundary). {@code null} is <em>not</em> "sum across all batches of a
 * tracked product" — that is a genuinely different query (a sales availability check needs it,
 * with a reservation-aware definition of "available"), and it arrives as its own method with that
 * caller rather than being guessed at here. Calling {@link #onHand} with {@code batchId == null}
 * for a batch-tracked product returns {@code 0}.
 */
public interface StockAvailabilityQuery {

    /** Zero for a warehouse/product/batch combination with no balance row at all — never an error. */
    BigDecimal onHand(UUID warehouseId, UUID productId, UUID batchId);

    /** On-hand minus reserved. Today, simply {@link #onHand} — see the class javadoc. */
    BigDecimal available(UUID warehouseId, UUID productId, UUID batchId);
}
