package com.oakebase.sales.internal.web.request;

import com.oakebase.sales.api.type.Frequency;
import com.oakebase.sales.internal.service.command.UpdateRecurringOrderTemplateCommand;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** Full replace of every editable field — mirrors {@code UpdateWarehouseRequest}'s own shape. */
public record UpdateRecurringOrderTemplateRequest(
        @NotNull @Positive @Digits(integer = 13, fraction = 6) BigDecimal quantity,
        @PositiveOrZero @Digits(integer = 15, fraction = 4) BigDecimal unitPrice,
        @NotNull Frequency frequency,
        @Min(1) @Max(7) Short dayOfWeek,
        @Size(max = 500) String memo) {

    public UpdateRecurringOrderTemplateCommand toCommand() {
        return new UpdateRecurringOrderTemplateCommand(quantity, unitPrice, frequency, dayOfWeek, memo);
    }
}
