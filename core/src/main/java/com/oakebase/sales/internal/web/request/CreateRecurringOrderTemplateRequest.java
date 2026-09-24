package com.oakebase.sales.internal.web.request;

import com.oakebase.sales.internal.service.command.CreateRecurringOrderTemplateCommand;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** @param everyNWeeks 1 (the default) = every week; 2 = every other week, from {@code startsOn}'s week */
public record CreateRecurringOrderTemplateRequest(
        @NotNull UUID organizationId,
        @NotNull UUID branchId,
        @NotNull UUID warehouseId,
        @NotNull UUID customerId,
        @Min(1) @Max(52) Integer everyNWeeks,
        @NotNull LocalDate startsOn,
        LocalDate endsOn,
        @Size(max = 500) String memo,
        @NotEmpty @Size(max = 50) List<@Valid @NotNull DeliverySlotRequest> slots) {

    public CreateRecurringOrderTemplateCommand toCommand() {
        return new CreateRecurringOrderTemplateCommand(organizationId, branchId, warehouseId,
                customerId, everyNWeeks == null ? 1 : everyNWeeks, startsOn, endsOn, memo,
                slots.stream().map(DeliverySlotRequest::toCommand).toList());
    }
}
