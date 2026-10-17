package com.oakebase.inventory.api.query;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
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

    /** Zero for a location/product/batch combination with no balance row at all — never an error. */
    BigDecimal onHand(UUID locationId, UUID productId, UUID batchId);

    /** On-hand minus reserved. Can be negative: since plan 17 a recorded loss may leave a row
     *  holding more than it has on hand. */
    BigDecimal available(UUID locationId, UUID productId, UUID batchId);

    /**
     * Sum of {@link #available} across every {@code ACTIVE} batch of a batch-tracked product, or
     * the single nil-sentinel row for an untracked one — what a sales availability check actually
     * needs (plan 09's "Out of scope," built in plan 11 once reservations exist to make "available"
     * mean something other than "on hand"). Each batch counts as at least zero, the same as
     * {@code reserve} — see {@link #availableAcrossBatchesNotExpiringBefore}.
     */
    BigDecimal availableAcrossBatches(UUID locationId, UUID productId);

    /**
     * {@link #availableAcrossBatches(UUID, UUID)} for many products at one location, in one statement (core plan 30) - what
     * a planning view needs instead of one call per row. Same meaning per product: an untracked product's single row,
     * on-hand minus reserved (it can be negative); a batch-tracked product the sum over its {@code ACTIVE} batches, each
     * counted at least zero. A product with no balance row at this location is absent from the map (read it as zero);
     * an empty collection runs no query.
     */
    Map<UUID, BigDecimal> availableAcrossBatches(UUID locationId, Collection<UUID> productIds);

    /**
     * Like {@link #availableAcrossBatches}, but additionally excludes any batch expiring before
     * {@code notExpiringBefore}, in the location's own organization's timezone — the identical
     * shelf-life floor {@code ReservationService#reserve}'s own FEFO pass applies. What a caller
     * doing a best-effort re-reservation should check instead of {@link #availableAcrossBatches}
     * alone: {@code availableAcrossBatches} counts a batch expiring tomorrow the same as one
     * expiring next year, so a caller that pre-checks with it and then calls {@code reserve} can
     * still watch {@code reserve} throw {@code INSUFFICIENT_STOCK} on stock this method just said
     * was there (module-auditor/definition-of-done-auditor, third pass, live — a short-shelf-life
     * batch reversal refused outright with a misleading message, since the reversal was, if
     * anything, adding stock back). Each batch counts as at least zero — since plan 17 a batch can
     * hold more than it has on hand, and {@code reserve} never draws a negative amount from one, so
     * summing raw per-batch figures would hide stock on the other batches.
     */
    BigDecimal availableAcrossBatchesNotExpiringBefore(UUID locationId, UUID productId,
                                                        Instant notExpiringBefore);
}
