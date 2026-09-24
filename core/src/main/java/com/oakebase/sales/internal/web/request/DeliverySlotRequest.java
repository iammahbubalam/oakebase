package com.oakebase.sales.internal.web.request;

import com.oakebase.sales.api.type.DeliverySlotKind;
import com.oakebase.sales.internal.service.command.DeliverySlotCommand;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * @param weekday  {@code WEEKDAY} only — ISO-8601, 1 = Monday .. 7 = Sunday
 * @param monthDay {@code MONTH_DAY} only — 1..31; past a short month's end means its last day
 * @param onDate   {@code DATE} only
 */
public record DeliverySlotRequest(
        @NotNull DeliverySlotKind kind,
        @Min(1) @Max(7) Short weekday,
        @Min(1) @Max(31) Short monthDay,
        LocalDate onDate,
        @NotNull UUID productId,
        @NotNull UUID uomId,
        @NotNull @Positive @Digits(integer = 13, fraction = 6) BigDecimal quantity) {

    DeliverySlotCommand toCommand() {
        return new DeliverySlotCommand(kind, weekday, monthDay, onDate, productId, uomId, quantity);
    }
}
