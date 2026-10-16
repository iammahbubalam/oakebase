package com.oakebase.inventory.api.view;

import com.oakebase.shared.Address;
import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

/**
 * A location stock can be held at, for a picker (core plans 23 and 25): the contact details a person needs
 * to choose the nearest or the farthest one, and the business's own word for what kind of place it is
 * (STORE, WAREHOUSE, SHOWROOM…) - for display and filtering only; nothing may branch on it (rule 20).
 */
public record LocationOptionView(
        UUID id,
        Code code,
        String name,
        @Nullable String typeCode,
        Address address,
        @Nullable String phone,
        @Nullable String email) {
}
