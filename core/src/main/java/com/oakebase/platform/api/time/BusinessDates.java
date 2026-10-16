package com.oakebase.platform.api.time;

import java.time.Instant;

/**
 * Whether a date is one the business can believe (core plan 27). Asked where a date becomes <em>permanent</em> - when a
 * journal entry or a stock movement is written - and nowhere else: a prepared draft or an order dated ahead is
 * legitimate and creates no ledger fact.
 *
 * <p>The limits are the deployment's (single-tenant: configured, not modified), so the rule needs no organization and
 * no timezone: it compares absolute instants against {@code now} with a 24-hour default skew that covers every zone.
 */
public interface BusinessDates {

    /**
     * @param occurredAt the business date of the fact about to be recorded
     * @param historical {@code true} for a fact that legitimately describes the past - an opening balance dated at the
     *                   start of the year. Skips the back-dating window only; the future limit always applies.
     * @throws com.oakebase.platform.api.error.DomainException {@code COMMON.DATE_TOO_FAR_AHEAD} or
     *                   {@code COMMON.DATE_TOO_FAR_BACK}, naming the date and the limit
     */
    void requireAcceptable(Instant occurredAt, boolean historical);
}
