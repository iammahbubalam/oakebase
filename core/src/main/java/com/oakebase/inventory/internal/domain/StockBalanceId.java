package com.oakebase.inventory.internal.domain;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * {@code @IdClass} companion for {@link StockBalance}. This row's identity IS the
 * (location, product, batch) triple — there is no separate surrogate key, because the triple
 * already uniquely and meaningfully identifies "the balance," and a uuidv7 id here would be a
 * second identity for the same fact.
 */
public class StockBalanceId implements Serializable {
    @java.io.Serial
    private static final long serialVersionUID = 1L;

    private UUID locationId;
    private UUID productId;
    private UUID batchId;

    public StockBalanceId() {
    }

    public StockBalanceId(UUID locationId, UUID productId, UUID batchId) {
        this.locationId = locationId;
        this.productId = productId;
        this.batchId = batchId;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof StockBalanceId that)) {
            return false;
        }
        return Objects.equals(locationId, that.locationId)
                && Objects.equals(productId, that.productId)
                && Objects.equals(batchId, that.batchId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(locationId, productId, batchId);
    }
}
