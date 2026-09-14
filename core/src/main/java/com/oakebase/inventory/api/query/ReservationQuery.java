package com.oakebase.inventory.api.query;

import com.oakebase.inventory.api.view.StockReservationView;

import java.util.List;
import java.util.UUID;

public interface ReservationQuery {

    /** Every reservation row against one order document, any status — traceability, spec §7.4. */
    List<StockReservationView> findBySourceDoc(String sourceDocType, UUID sourceDocId);

    boolean existsActiveForSourceDoc(String sourceDocType, UUID sourceDocId);

    /**
     * What's still {@code ACTIVE} against a batch — a recall's first question. Called from
     * {@code block()} and from {@code BatchExpirySweeper} so a hold against a batch that just
     * became unusable is surfaced rather than silently stranded (plan 11's design review).
     */
    List<StockReservationView> findActiveByBatch(UUID batchId);
}
