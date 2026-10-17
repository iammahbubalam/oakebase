package com.oakebase.inventory.api.view;

import com.oakebase.inventory.api.type.ReservationStatus;
import com.oakebase.organization.api.view.LocationRef;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * A row of the reservations list ({@code GET /inventory/reservations}): {@link StockReservationView}'s fields plus the
 * location's current id, code and name, so the screen need not look it up (core plan 29). A separate record so the view
 * {@code sales} reads inside its own transactions stays as it was; only the list carries the label, resolved once per page.
 */
public record StockReservationListView(
        UUID id,
        UUID locationId,
        LocationRef location,
        UUID productId,
        /* {@code null} for an untracked product's single balance row - the nil-uuid sentinel never leaves this module. */
        @Nullable UUID batchId,
        BigDecimal quantity,
        BigDecimal quantityConsumed,
        BigDecimal remaining,
        String sourceDocType,
        UUID sourceDocId,
        UUID sourceDocLineId,
        ReservationStatus status,
        Instant expiresAt,
        long version) {

    public static StockReservationListView of(StockReservationView reservation, LocationRef location) {
        return new StockReservationListView(reservation.id(), reservation.locationId(), location, reservation.productId(),
                reservation.batchId(), reservation.quantity(), reservation.quantityConsumed(), reservation.remaining(),
                reservation.sourceDocType(), reservation.sourceDocId(), reservation.sourceDocLineId(), reservation.status(),
                reservation.expiresAt(), reservation.version());
    }
}
