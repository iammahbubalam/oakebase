package com.oakebase.inventory.internal.service;

import com.oakebase.inventory.api.type.ReservationStatus;
import com.oakebase.inventory.internal.domain.Reservation;
import com.oakebase.inventory.internal.domain.StockBalance;
import com.oakebase.inventory.internal.persistence.ReservationRepository;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Flips a reservation {@code ACTIVE -> EXPIRED} once {@code expires_at} has passed, and gives
 * {@code stock_balance.quantity_reserved} back (spec §8.3: "without expiry, abandoned orders
 * permanently sterilise stock"). One reservation per transaction, deliberately — not one bulk
 * {@code UPDATE} like {@link BatchExpirySweeper} — because each row also needs a {@code stock_balance}
 * row lock (the same one a live {@code reserve()}/{@code consume()}/adjustment could be holding);
 * a single sweep-wide transaction would hold every one of those locks for the sweep's whole
 * duration, exactly the unbounded-lock-wait problem this project already fixed once for
 * {@code accounting}'s posting path.
 *
 * <p>Calls {@code TransactionTemplate} directly rather than a {@code @Transactional} method on this
 * same bean — self-invocation does not go through the Spring proxy, so an internal call would
 * silently run with no transaction at all.
 *
 * <p>Writes one {@code audit_log} summary per run, not per row: a stock hold vanishing with nothing
 * to ask "why" was a named gap in the first draft's design review.
 */
@Service
class ReservationExpirySweeper {

    private static final Logger log = LoggerFactory.getLogger(ReservationExpirySweeper.class);
    private static final int PAGE_SIZE = 200;
    private static final int MAX_PASSES_PER_RUN = 50;

    private final ReservationRepository reservations;
    private final InventoryService inventory;
    private final AuditLog audit;
    private final TransactionTemplate transactions;

    ReservationExpirySweeper(ReservationRepository reservations, InventoryService inventory,
                             AuditLog audit, PlatformTransactionManager transactionManager) {
        this.reservations = reservations;
        this.inventory = inventory;
        this.audit = audit;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelayString = "PT15M", initialDelayString = "PT3M")
    public void sweep() {
        int expiredCount = 0;
        try {
            for (int pass = 0; pass < MAX_PASSES_PER_RUN; pass++) {
                List<UUID> due = transactions.execute(status -> reservations
                        .findByStatusAndExpiresAtBefore(ReservationStatus.ACTIVE, Instant.now(),
                                PageRequest.of(0, PAGE_SIZE))
                        .stream().map(Reservation::getId).toList());
                if (due == null || due.isEmpty()) {
                    break;
                }
                for (UUID id : due) {
                    // One row this sweeper cannot process (e.g. a stock_balance/reservation drift
                    // that trips stock_balance_reserved_not_negative) must not abort the whole run:
                    // the naive version let that exception propagate out of the loop entirely, so a
                    // single permanently-bad row — always first in expires_at order — silently
                    // stalled every reservation behind it, forever, since the next run re-queries
                    // the same page 0 and hits it again first. Found by the plan 11 module-auditor
                    // pass. Logged loudly rather than swallowed — this is real drift, not routine.
                    try {
                        if (Boolean.TRUE.equals(transactions.execute(status -> expireOne(id)))) {
                            expiredCount++;
                        }
                    } catch (RuntimeException e) {
                        log.error("could not expire reservation {} — skipped, will retry next run", id, e);
                    }
                }
                if (due.size() < PAGE_SIZE) {
                    break;
                }
            }
        } finally {
            // In a finally, not after the loop: a page-fetch failure (not just a per-row one) must
            // still report whatever this run actually expired before it hit trouble.
            if (expiredCount > 0) {
                audit.record("INVENTORY.RESERVATIONS_EXPIRED", "SWEEP", null, Map.of("count", expiredCount));
                log.info("expired {} reservations past their expires_at", expiredCount);
            }
        }
    }

    /**
     * @return whether this row was actually expired here — {@code false} if it vanished or was
     *         already transitioned out of {@code ACTIVE} by a concurrent manual release between
     *         the query and this transaction, which is not this sweeper's problem to report.
     */
    private boolean expireOne(UUID reservationId) {
        Reservation reservation = reservations.findById(reservationId).orElse(null);
        if (reservation == null) {
            return false;
        }
        BigDecimal amount;
        try {
            amount = reservation.expire();
        } catch (DomainException e) {
            return false;
        }
        if (amount.signum() > 0) {
            StockBalance balance = inventory.lockOrCreateBalance(reservation.getWarehouseId(),
                    reservation.getProductId(), reservation.getBatchId());
            balance.removeReservation(amount);
        }
        reservations.save(reservation);
        return true;
    }
}
