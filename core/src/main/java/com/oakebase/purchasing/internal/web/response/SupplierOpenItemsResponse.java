package com.oakebase.purchasing.internal.web.response;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * A supplier's open items: what the business still owes them and money paid ahead that is not yet applied.
 *
 * @param asOf        the day this is the position at (the end of it, in the organization's time zone); null means now
 * @param billsOpen   the sum of the open bills
 * @param creditsOpen the sum of the unapplied money - what the supplier holds of the business's, not netted against the bills
 */
public record SupplierOpenItemsResponse(UUID supplierId, @Nullable LocalDate asOf, List<SupplierOpenItemResponse> items,
                                        BigDecimal billsOpen, BigDecimal creditsOpen) {
}
