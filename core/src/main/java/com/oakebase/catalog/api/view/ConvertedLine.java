package com.oakebase.catalog.api.view;

import java.math.BigDecimal;

/**
 * A quantity and its unit cost, converted together as one value — never separately. Splitting them
 * across two calls is exactly the bug plan 12's design review found live: a quantity converted from
 * case to kilogram with the cost left at the case-priced figure inflates inventory by the
 * conversion factor while every balance check still passes, because both sides of the resulting
 * ledger entry carry the identical wrong number.
 */
public record ConvertedLine(BigDecimal quantity, BigDecimal unitCost) {
}
