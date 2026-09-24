package com.oakebase.sales.internal.service.command;

import java.time.LocalDate;
import java.util.List;

public record UpdateRecurringOrderTemplateCommand(
        int everyNWeeks, LocalDate startsOn, LocalDate endsOn, String memo,
        List<DeliverySlotCommand> slots) {
}
