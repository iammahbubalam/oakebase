package com.oakebase.accounting.api.query;

import java.math.BigDecimal;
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
}
