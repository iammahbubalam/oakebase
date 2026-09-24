package com.oakebase.customer.api.command;

import com.oakebase.customer.api.type.PriceCategory;
import com.oakebase.customer.api.view.CustomerView;

import java.util.UUID;

/**
 * Creating a customer from outside this module — today, the quick-sale counter taking a new buyer's
 * name and phone number in the same step as the sale (plan 16). Unlike this module's read contracts,
 * it <strong>is</strong> authorization-checked: the caller needs {@code CUSTOMER.MANAGE} at the
 * organization, exactly as {@code POST /api/v1/customers} does, so a counter account without it can
 * only sell to existing customers.
 */
public interface CustomerRegistration {

    /**
     * Creates an active customer at stage {@code CUSTOMER}, source {@code WALK_IN}, with a
     * generated code ({@code C-000001}, …) and the given phone number, normalized.
     *
     * @throws com.oakebase.platform.api.error.DomainException
     *         {@code CUSTOMER.PHONE_TAKEN} if another live customer in the organization has the number
     *         (archived ones have released it);
     *         {@code CUSTOMER.PHONE_INVALID}; {@code COMMON.FORBIDDEN} without {@code CUSTOMER.MANAGE}
     */
    CustomerView registerAtCounter(UUID organizationId, String name, String phone,
                                   PriceCategory priceCategory);
}
