package com.oakebase.sales.internal.web.view;

import com.oakebase.sales.api.type.PriceSource;

import java.math.BigDecimal;

/** The value an order screen pre-fills — editable; {@code source} says where it came from. */
public record PriceSuggestionResponse(BigDecimal unitPrice, PriceSource source) {
}
