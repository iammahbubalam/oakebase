package com.oakebase.inventory.api.query;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * What {@code purchasing}/{@code sales} ask before confirming an order. Kept minimal — reservations
 * do not exist until the next inventory plan, so {@link #available} is on-hand only for now; it
 * grows to subtract {@code quantity_reserved} the day that column starts being written.
 *
 * @implNote {@code batchId} is nullable in every method here — {@code null} means the caller does
 *     not care which batch, or the product is untracked; the nil-uuid balance-row sentinel never
 *     crosses this boundary.
 */
public interface StockAvailabilityQuery {

    /** Zero for a warehouse/product/batch combination with no balance row at all — never an error. */
    BigDecimal onHand(UUID warehouseId, UUID productId, UUID batchId);

    /** On-hand minus reserved. Today, simply {@link #onHand} — see the class javadoc. */
    BigDecimal available(UUID warehouseId, UUID productId, UUID batchId);
}
