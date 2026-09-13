package com.oakebase.catalog.internal.service.command;

import java.math.BigDecimal;
import java.util.UUID;

/** @param callerOrganizationId see {@link CreateTaxCodeCommand}. */
public record UpdateTaxCodeCommand(
        UUID callerOrganizationId,
        String name,
        BigDecimal rate,
        boolean priceInclusive,
        UUID inputAccountId,
        UUID outputAccountId) {
}
