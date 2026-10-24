package com.oakebase.accounting.api.query;

import com.oakebase.accounting.api.view.InstalmentView;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Splits a document's total by a payment term (core plan 43, X3e) - for {@code sales} and {@code purchasing}, which turn the
 * instalments into one receivable or payable line each. No authorization check: a module-to-module contract, the caller has
 * authorized its own document.
 */
public interface PaymentTermQuery {

    /**
     * The instalments of {@code total} under the term, from {@code from}: each is the term's share rounded to money scale, an
     * instalment that rounds away is dropped and the last takes the remainder - so every instalment is positive and they add up
     * to {@code total} exactly. In due order.
     *
     * @throws com.oakebase.platform.api.error.DomainException {@code ACCOUNTING.PAYMENT_TERM_NOT_FOUND} if the
     *         term does not exist in the organization (the same answer for another organization's);
     *         {@code ACCOUNTING.PAYMENT_TERM_ARCHIVED} if it is archived
     * @throws IllegalArgumentException if {@code total} is not positive
     */
    List<InstalmentView> schedule(UUID organizationId, UUID paymentTermId, BigDecimal total, LocalDate from);

    /**
     * The day the final instalment of the term falls due, counted from {@code from} - what a document that records one due date
     * (a supplier invoice) records when it is paid by a term. Same errors as {@link #schedule}.
     */
    LocalDate lastDueOn(UUID organizationId, UUID paymentTermId, LocalDate from);
}
