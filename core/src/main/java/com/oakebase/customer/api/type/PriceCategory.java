package com.oakebase.customer.api.type;

/**
 * How the business groups its customers for selling (plan 16). A label only — for lists and
 * reports; a price always comes from the customer's own price, never from this. Must stay in
 * lockstep with {@code V8__customer.sql}'s {@code customer_price_category_valid} CHECK.
 */
public enum PriceCategory {
    BULK,
    RETAIL,
    KHUCHRA
}
