package com.oakebase.accounting.api.query;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * The outstanding receivable for a customer — Σ(debit − credit) on journal lines against an
 * {@code AR_CONTROL} account tagged with this customer id. A positive number is money owed to the
 * business. This is the figure {@code sales}' credit check reads against the customer's limit.
 *
 * <p>The subledger <em>is</em> the general ledger (spec §9.5), so this cannot drift from the trial
 * balance. No authorization check — module-to-module contract.
 */
public interface CustomerExposureQuery {

    BigDecimal outstandingReceivable(UUID customerId);
}
