package com.oakebase.sales.internal.web.request;

import com.oakebase.sales.internal.service.command.PriceSalesOrderLineCommand;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.util.UUID;

/** A DRAFT line's price, per unit of the line's own unit (plan 16). */
public record PriceSalesOrderLineRequest(
        @NotNull @PositiveOrZero @Digits(integer = 15, fraction = 4) BigDecimal unitPrice) {

    public PriceSalesOrderLineCommand toCommand(UUID salesOrderId, UUID lineId) {
        return new PriceSalesOrderLineCommand(salesOrderId, lineId, unitPrice);
    }
}
