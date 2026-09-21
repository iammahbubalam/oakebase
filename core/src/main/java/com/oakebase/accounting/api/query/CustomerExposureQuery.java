package com.oakebase.accounting.api.query;

import com.oakebase.accounting.api.view.CustomerStatementLine;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The outstanding receivable for a customer — Σ(debit − credit) on journal lines against the
 * given organization's {@code AR_CONTROL} account tagged with this customer id. A positive number
 * is money owed to the business. This is the figure {@code sales}' credit check reads against the
 * customer's limit.
 *
 * <p>{@code organizationId} scopes the exposure to one organization deliberately: a customer
 * trading with two organizations in the same deployment gets two independent figures, matched to
 * how a per-org credit limit is set. The caller always has this id already — it is the
 * organization the sales document itself belongs to.
 *
 * <p>The subledger <em>is</em> the general ledger (spec §9.5), so this cannot drift from the trial
 * balance. No authorization check — module-to-module contract.
 */
public interface CustomerExposureQuery {

    BigDecimal outstandingReceivable(UUID organizationId, UUID customerId);

    /**
     * Every sale (a {@code SALES_INVOICE} entry debiting AR_CONTROL for this customer) and every
     * receipt (an entry crediting it) between {@code from} and {@code to} (either or both
     * {@code null} for unbounded), oldest first — plan 14's customer statement: what was sold on
     * which date, what was received on which date, and which sale each receipt settled. Mirrors
     * {@code SupplierExposureQuery.statementFor} exactly, in every way but its name: both interfaces
     * are implemented by the one {@code LedgerQueryImpl}, and a class cannot declare two methods
     * with the same name and parameter types that differ only by generic return type (erasure makes
     * them identical) — {@code statementFor} was already taken.
     */
    List<CustomerStatementLine> customerStatementFor(UUID organizationId, UUID customerId,
                                                      Instant from, Instant to);
}
