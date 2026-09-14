package com.oakebase.inventory.internal.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The automatic {@code Batch} expiry transition plan 09 deferred — see its "Out of scope."
 * Hourly, {@code SessionPruner}'s shape: cheap, so a small batch is invisible and the exact cadence
 * doesn't matter.
 *
 * <p>A single bulk {@code UPDATE}, not one transaction per row — unlike
 * {@link ReservationExpirySweeper}, this touches no {@code stock_balance} row and takes no lock
 * contended by a live transaction, so there is nothing to gain from splitting it up. {@code BLOCKED}
 * batches are excluded by the {@code WHERE status = 'ACTIVE'} predicate itself, which is also how
 * plan 11's decision not to auto-expire a manual hold is enforced — a recall stays a recall.
 *
 * <p>"Past its date" is evaluated in each batch's own organization's timezone (joining
 * {@code catalog.product} → {@code organization.organization}), not the server's — the identical
 * reasoning {@code FiscalCalendarService} already uses for period boundaries. Getting this wrong
 * would expire a batch up to a business day early or late for any organization not on UTC.
 */
@Service
class BatchExpirySweeper {

    private static final Logger log = LoggerFactory.getLogger(BatchExpirySweeper.class);

    private static final String EXPIRE_DUE_BATCHES_SQL = """
            UPDATE inventory.batch b
            SET status = 'EXPIRED'
            FROM catalog.product p, organization.organization o
            WHERE b.product_id = p.id
              AND p.organization_id = o.id
              AND b.status = 'ACTIVE'
              AND b.expires_on IS NOT NULL
              AND b.expires_on < (now() AT TIME ZONE o.timezone)::date
            """;

    private final JdbcTemplate jdbc;

    BatchExpirySweeper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT2M")
    @Transactional
    public void sweep() {
        int expired = jdbc.update(EXPIRE_DUE_BATCHES_SQL);
        if (expired > 0) {
            log.info("expired {} batches past their expires_on", expired);
        }
    }
}
