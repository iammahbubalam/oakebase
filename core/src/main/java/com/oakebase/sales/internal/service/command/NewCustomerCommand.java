package com.oakebase.sales.internal.service.command;

import com.oakebase.customer.api.type.PriceCategory;

/** A buyer named at the counter instead of by id (plan 16): matched by phone if already known,
 *  otherwise registered in the same transaction as the sale. */
public record NewCustomerCommand(String name, String phone, PriceCategory priceCategory) {
}
