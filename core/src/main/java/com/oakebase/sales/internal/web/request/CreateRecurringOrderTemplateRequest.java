package com.oakebase.sales.internal.web.request;

import com.oakebase.sales.api.type.Frequency;
import com.oakebase.sales.internal.service.command.CreateRecurringOrderTemplateCommand;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

/** @param dayOfWeek ISO-8601 (1 = Monday .. 7 = Sunday) — required for {@code WEEKLY}, must be
 *                   omitted for {@code DAILY}. */
public record CreateRecurringOrderTemplateRequest(
        @NotNull UUID organizationId,
        @NotNull UUID branchId,
        @NotNull UUID warehouseId,
        @NotNull UUID customerId,
        @NotNull UUID productId,
        @NotNull UUID uomId,
        @NotNull @Positive @Digits(integer = 13, fraction = 6) BigDecimal quantity,
        @PositiveOrZero @Digits(integer = 15, fraction = 4) BigDecimal unitPrice,
        @NotNull Frequency frequency,
        @Min(1) @Max(7) Short dayOfWeek,
        @Size(max = 500) String memo) {

    public CreateRecurringOrderTemplateCommand toCommand() {
        return new CreateRecurringOrderTemplateCommand(organizationId, branchId, warehouseId,
                customerId, productId, uomId, quantity, unitPrice, frequency, dayOfWeek, memo);
    }
}
