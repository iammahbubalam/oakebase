package com.oakebase.sales.internal.web.view;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * A customer's open items: what they still owe and money they paid that is not yet applied.
 *
 * @param asOf        the day this is the position at (the end of it, in the organization's time zone); null means now
 * @param billsOpen   the sum of the open bills
 * @param creditsOpen the sum of the unapplied money - what the customer has with the business, not netted against the bills
 */
public record CustomerOpenItemsResponse(UUID customerId, @Nullable LocalDate asOf, List<CustomerOpenItemResponse> items,
                                        BigDecimal billsOpen, BigDecimal creditsOpen) {
}
