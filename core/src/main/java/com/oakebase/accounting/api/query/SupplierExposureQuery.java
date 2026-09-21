package com.oakebase.accounting.api.query;

import com.oakebase.accounting.api.view.SupplierStatementLine;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The outstanding payable to a supplier — Σ(credit − debit) on journal lines against the given
 * organization's {@code AP_CONTROL} account tagged with this supplier id. A positive number is
 * money the business owes. AP is a credit-normal control account, so the sign is flipped from
 * {@link CustomerExposureQuery} on purpose, to keep "what we owe" positive.
 *
 * <p>{@code organizationId} scopes the exposure the same way {@link CustomerExposureQuery} does —
 * see its javadoc.
 *
 * <p>No authorization check — module-to-module contract.
 */
public interface SupplierExposureQuery {

    BigDecimal outstandingPayable(UUID organizationId, UUID supplierId);

    /**
     * Every purchase (a `SUPPLIER_INVOICE` or `DIRECT_PURCHASE` entry crediting AP_CONTROL for this
     * supplier) and every payment (an entry debiting it) between {@code from} and {@code to}
     * (either or both {@code null} for unbounded), oldest first — plan 13's supplier statement: what
     * was bought on which date, what was paid on which date, and which purchase each payment
     * settled.
     */
    List<SupplierStatementLine> statementFor(UUID organizationId, UUID supplierId,
                                             Instant from, Instant to);
}
