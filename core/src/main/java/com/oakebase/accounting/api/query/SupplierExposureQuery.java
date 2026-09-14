package com.oakebase.accounting.api.query;

import java.math.BigDecimal;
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
}
