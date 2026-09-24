package com.oakebase.sales.internal.web.request;

import com.oakebase.sales.internal.service.command.SetCustomerPriceCommand;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** @param effectiveFrom optional — omitted, the price applies from now */
public record SetCustomerPriceRequest(
        @NotNull UUID organizationId,
        @NotNull UUID customerId,
        @NotNull UUID productId,
        @NotNull UUID uomId,
        @NotNull @PositiveOrZero @Digits(integer = 15, fraction = 4) BigDecimal unitPrice,
        Instant effectiveFrom) {

    public SetCustomerPriceCommand toCommand() {
        return new SetCustomerPriceCommand(organizationId, customerId, productId, uomId, unitPrice,
                effectiveFrom);
    }
}
