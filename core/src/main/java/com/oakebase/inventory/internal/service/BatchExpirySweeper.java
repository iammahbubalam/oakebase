package com.oakebase.inventory.internal.service;

import com.oakebase.inventory.api.query.ReservationQuery;
import com.oakebase.inventory.api.type.BatchStatus;
import com.oakebase.inventory.internal.domain.Batch;
import com.oakebase.inventory.internal.persistence.BatchRepository;
import com.oakebase.platform.api.audit.AuditLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The automatic {@code Batch} expiry transition plan 09 deferred — see its "Out of scope."
 * Hourly, {@code SessionPruner}'s shape: cheap, so a small batch is invisible and the exact cadence
 * doesn't matter.
 *
 * <p>One reservation per transaction, same reasoning as {@link ReservationExpirySweeper} — each row
 * goes through {@link Batch#expire()} (rather than a bulk {@code UPDATE}) so {@code @Version} and
 * {@code updated_at} advance correctly and a concurrent {@code block()} loses cleanly instead of
 * being silently overwritten by a stale bulk write. Routing through the aggregate method also gives
 * it the real caller its javadoc always claimed it had — the module-auditor pass on plan 11 found a
 * first-draft bulk {@code UPDATE} that bypassed it entirely.
 *
 * <p>Also surfaces, in the run's {@code audit_log} summary, how many {@code ACTIVE} reservations
 * were left pinned to a batch this run just expired — plan 11's own "In scope" promised this and
 * the first draft never wired it: an open hold against a batch that can no longer be issued from is
 * otherwise invisible until the reservation's own, possibly much later, {@code expires_at}.
 *
 * <p>{@code BLOCKED} batches are excluded by the candidate query's {@code WHERE status = 'ACTIVE'}
 * predicate — a recall stays a recall; the automatic sweep never relabels one.
 *
 * <p>"Past its date" is evaluated in each batch's own organization's timezone (joining
 * {@code catalog.product} → {@code organization.organization}), not the server's — the identical
 * reasoning {@code FiscalCalendarService} already uses for period boundaries.
 */
@Service
class BatchExpirySweeper {

    private static final Logger log = LoggerFactory.getLogger(BatchExpirySweeper.class);
    private static final int PAGE_SIZE = 200;
    private static final int MAX_PASSES_PER_RUN = 50;

    private static final String DUE_BATCH_IDS_SQL = """
            SELECT b.id
            FROM inventory.batch b
            JOIN catalog.product p ON p.id = b.product_id
            JOIN organization.organization o ON o.id = p.organization_id
            WHERE b.status = 'ACTIVE'
              AND b.expires_on IS NOT NULL
              AND b.expires_on < (now() AT TIME ZONE o.timezone)::date
            LIMIT ?
            """;

    private final JdbcTemplate jdbc;
    private final BatchRepository batches;
    private final ReservationQuery reservations;
    private final AuditLog audit;
    private final TransactionTemplate transactions;

    BatchExpirySweeper(JdbcTemplate jdbc, BatchRepository batches, ReservationQuery reservations,
                       AuditLog audit, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.batches = batches;
        this.reservations = reservations;
        this.audit = audit;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT2M")
    public void sweep() {
        int expiredCount = 0;
        int strandedCount = 0;
        try {
            for (int pass = 0; pass < MAX_PASSES_PER_RUN; pass++) {
                List<UUID> due = transactions.execute(status ->
                        jdbc.queryForList(DUE_BATCH_IDS_SQL, UUID.class, PAGE_SIZE));
                if (due == null || due.isEmpty()) {
                    break;
                }
                for (UUID id : due) {
                    // One row this sweeper cannot process must not abort the whole run — the naive
                    // version let an exception here propagate out of the loop entirely, so a single
                    // permanently-bad row (always first in the unordered candidate query, re-run
                    // every pass) silently stalled every batch behind it forever. Same defect,
                    // same fix, as ReservationExpirySweeper — found missing here by the plan 11
                    // definition-of-done pass, which proved it live with an injected failure.
                    try {
                        Integer stranded = transactions.execute(status -> expireOne(id));
                        if (stranded != null) {
                            expiredCount++;
                            strandedCount += stranded;
                        }
                    } catch (RuntimeException e) {
                        log.error("could not expire batch {} — skipped, will retry next run", id, e);
                    }
                }
                if (due.size() < PAGE_SIZE) {
                    break;
                }
            }
        } finally {
            // In a finally, not after the loop: a page-fetch failure must still report whatever
            // this run actually expired before it hit trouble.
            if (expiredCount > 0) {
                Map<String, Object> detail = new LinkedHashMap<>();
                detail.put("count", expiredCount);
                if (strandedCount > 0) {
                    detail.put("strandedReservations", strandedCount);
                }
                audit.record("INVENTORY.BATCHES_EXPIRED", "SWEEP", null, detail);
                log.info("expired {} batches past their expires_on ({} stranded ACTIVE reservations)",
                        expiredCount, strandedCount);
            }
        }
    }

    /**
     * @return how many {@code ACTIVE} reservations are now stranded against this batch, or
     *         {@code null} if this row was not actually expired here — vanished, or already moved
     *         out of {@code ACTIVE} by a concurrent {@code block()} between the query and this
     *         transaction, which is not this sweeper's problem to report.
     */
    private Integer expireOne(UUID batchId) {
        Batch batch = batches.findById(batchId).orElse(null);
        if (batch == null || batch.getStatus() != BatchStatus.ACTIVE) {
            return null;
        }
        batch.expire();
        batches.save(batch);
        return reservations.findActiveByBatch(batchId).size();
    }
}
