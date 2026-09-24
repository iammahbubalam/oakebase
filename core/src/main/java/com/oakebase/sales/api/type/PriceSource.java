package com.oakebase.sales.api.type;

/** Where an auto-filled selling price came from (plan 16), so the screen can say why. */
public enum PriceSource {
    /** The customer's own price, in force at that moment. */
    CUSTOMER,
    /** No customer price: the product's one flat catalog price, converted to the unit. */
    CATALOG
}
