package com.oakebase.inventory.internal.persistence;

import com.oakebase.inventory.api.type.ReservationStatus;
import com.oakebase.inventory.internal.domain.Reservation;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Module-private. */
public interface ReservationRepository extends JpaRepository<Reservation, UUID> {

    List<Reservation> findBySourceDocTypeAndSourceDocId(String sourceDocType, UUID sourceDocId);

    boolean existsBySourceDocTypeAndSourceDocIdAndStatus(
            String sourceDocType, UUID sourceDocId, ReservationStatus status);

    /** Line-granular — what {@code reserve()} checks before writing, so a replayed call is refused
     *  with a named code instead of surfacing as a raw {@code stock_reservation_line_once_idx}
     *  constraint violation (which the unique index still exists to catch under a genuine race). */
    boolean existsBySourceDocTypeAndSourceDocIdAndSourceDocLineIdAndStatus(
            String sourceDocType, UUID sourceDocId, UUID sourceDocLineId, ReservationStatus status);

    List<Reservation> findByBatchIdAndStatus(UUID batchId, ReservationStatus status);

    /**
     * A bounded page of what {@code ReservationExpirySweeper} should sweep this run —
     * {@code stock_reservation_status_expires_idx} covers it. {@code Pageable} caps the batch size
     * so one sweep run never opens an unbounded number of per-row transactions.
     */
    List<Reservation> findByStatusAndExpiresAtBefore(
            ReservationStatus status, Instant instant, Pageable pageable);
}
