package com.oakebase.sales.internal.web.request;

import com.oakebase.sales.internal.service.command.UpdateRecurringOrderTemplateCommand;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

/** Full replace of every editable field, the slots included — mirrors {@code UpdateWarehouseRequest}'s shape. */
public record UpdateRecurringOrderTemplateRequest(
        @Min(1) @Max(52) Integer everyNWeeks,
        @NotNull LocalDate startsOn,
        LocalDate endsOn,
        @Size(max = 500) String memo,
        @NotEmpty @Size(max = 50) List<@Valid @NotNull DeliverySlotRequest> slots) {

    public UpdateRecurringOrderTemplateCommand toCommand() {
        return new UpdateRecurringOrderTemplateCommand(everyNWeeks == null ? 1 : everyNWeeks,
                startsOn, endsOn, memo, slots.stream().map(DeliverySlotRequest::toCommand).toList());
    }
}
