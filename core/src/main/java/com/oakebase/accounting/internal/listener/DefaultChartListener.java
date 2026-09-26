package com.oakebase.accounting.internal.listener;

import com.oakebase.accounting.internal.service.DefaultChartService;
import com.oakebase.organization.api.event.OrganizationCreated;
import com.oakebase.organization.api.query.OrganizationQuery;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.UUID;

/**
 * Every organization gets a chart of accounts without anyone asking (core plan 18, C).
 *
 * <p><strong>{@code BEFORE_COMMIT}, not after — a deliberate exception to guide §2.5.</strong> The
 * guide's handlers run after commit, off the outbox, because they are side effects the command may
 * outlive. This one is not: an organization without a chart cannot post its first sale, so the two
 * commit together or not at all. It is still not an invariant (rule 2) — it creates data, it refuses
 * nothing — and a failure here rolls the organization back rather than leaving it half set up.
 *
 * <p>The start-up backfill covers organizations that predate this listener (the one {@code V3}
 * seeds, and any created before plan 18). Each organization is its own transaction, so one that
 * fails is logged and skipped instead of stopping start-up or the rest.
 */
@Component
class DefaultChartListener {

    private static final Logger log = LoggerFactory.getLogger(DefaultChartListener.class);

    private final DefaultChartService chart;
    private final OrganizationQuery organizations;

    DefaultChartListener(DefaultChartService chart, OrganizationQuery organizations) {
        this.chart = chart;
        this.organizations = organizations;
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    void on(OrganizationCreated event) {
        chart.provision(event.organizationId());
    }

    @EventListener(ApplicationReadyEvent.class)
    void backfill() {
        int created = 0;
        for (UUID organizationId : organizations.activeOrganizationIds()) {
            try {
                if (chart.provision(organizationId)) {
                    created++;
                }
            } catch (DataIntegrityViolationException e) {
                // Only a concurrent writer racing us to the same organization's first accounts
                // (account_code_unique / account_role_unique) lands here; it has set the chart up.
                log.warn("default chart for organization {} skipped: {}", organizationId,
                        e.getMostSpecificCause().getMessage());
            }
        }
        if (created > 0) {
            log.info("default chart backfill: {} organization(s) given a chart of accounts", created);
        }
    }
}
