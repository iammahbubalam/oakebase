package com.oakebase.inventory.api.view;

import java.math.BigDecimal;

/**
 * How much of one product a location could hand over right now (core plan 23c): what is on hand,
 * what is already held for confirmed orders, and the difference — in the product's base unit, counting
 * only batches that can still be issued. What a location looks at before asking a location for stock.
 */
public record StockAvailabilityView(LocationOptionView location, BigDecimal onHand, BigDecimal reserved,
                                    BigDecimal available) {
}
