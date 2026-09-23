package com.oakebase.sales.internal.service;

import com.oakebase.inventory.api.command.ReservationService;
import com.oakebase.inventory.api.command.ReserveStockCommand;
import com.oakebase.inventory.api.query.ReservationQuery;
import com.oakebase.inventory.api.type.ReservationStatus;
import com.oakebase.inventory.api.view.StockReservationView;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Re-reserves a sales order line's current remaining quantity after a delivery reversal gives some
 * of it back — {@code REQUIRES_NEW}, and a separate bean, for the identical reason {@code
 * identity.SessionRevocations} is: {@link ReservationService#reserve} is itself {@code @Transactional}
 * on another bean, so when it throws (no active batch left to cover the line, most likely — a
 * recall is the very reason a reversal often happens in the first place), Spring marks the
 * <em>whole shared transaction</em> rollback-only the instant the exception leaves {@code reserve}'s
 * own proxy — before the caller's own {@code catch} block ever runs. Catching it in {@code
 * DeliveryService} did not undo that mark (module-auditor, live: two reproduced 500s —
 * {@code UnexpectedRollbackException} at commit, the entire reversal rolled back, contradicting the
 * "best-effort, reversal always succeeds" design this class exists to actually deliver). Crossing a
 * bean boundary with its own {@code REQUIRES_NEW} transaction is what makes a failure here
 * containable: it rolls back only this method's own isolated transaction, leaving the caller's
 * (suspended, then resumed) transaction untouched, so the caller's {@code catch} finally does what
 * it always claimed to.
 *
 * <p>Releases whatever this order line's own {@code ACTIVE} reservations already are, then reserves
 * its current {@code remaining()} quantity fresh in one call, with no {@code batchId} pinned — FEFO
 * then draws only from {@code ACTIVE} batches by construction ({@code
 * ReservationServiceImpl#resolveCandidateBatchIds}), so a batch that became {@code BLOCKED}/{@code
 * EXPIRED} between the original delivery and this reversal is simply skipped rather than pinned and
 * refused. Per-line, not per-mirror-{@code DeliveryLine} — module-auditor, live: the previous,
 * per-line version re-checked a snapshot of "is anything already ACTIVE for this order line" taken
 * once before the whole loop, so a FEFO-split original delivery (two mirror lines for one order
 * line) tried to reserve the same order line twice, and the second call always hit {@code
 * RESERVATION_ALREADY_HELD} against the reservation the first call had just committed.
 */
@Service
class BestEffortReReservation {

    private final ReservationService reservationService;
    private final ReservationQuery reservationQuery;

    BestEffortReReservation(ReservationService reservationService, ReservationQuery reservationQuery) {
        this.reservationService = reservationService;
        this.reservationQuery = reservationQuery;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    void reReserve(UUID warehouseId, UUID productId, UUID salesOrderId, UUID salesOrderLineId,
                  BigDecimal remaining, Instant expiresAt) {
        for (StockReservationView reservation : reservationQuery.findBySourceDoc("SALES_ORDER", salesOrderId)) {
            if (salesOrderLineId.equals(reservation.sourceDocLineId())
                    && reservation.status() == ReservationStatus.ACTIVE) {
                reservationService.release(reservation.id());
            }
        }
        if (remaining.signum() > 0) {
            reservationService.reserve(new ReserveStockCommand(warehouseId, productId, null, remaining,
                    "SALES_ORDER", salesOrderId, salesOrderLineId, expiresAt));
        }
    }
}
