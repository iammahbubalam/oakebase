package com.oakebase.catalog.internal.service.command;

import com.oakebase.shared.Code;

import java.math.BigDecimal;
import java.util.UUID;

/** @param callerOrganizationId not stored — {@code tax_code} is global. See {@code CreateUomCommand}. */
public record CreateTaxCodeCommand(
        UUID callerOrganizationId,
        Code code,
        String name,
        BigDecimal rate,
        boolean priceInclusive,
        UUID inputAccountId,
        UUID outputAccountId) {
}
