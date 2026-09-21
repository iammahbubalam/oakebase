package com.oakebase.sales.internal.service.command;

import com.oakebase.sales.api.type.Frequency;

import java.math.BigDecimal;

public record UpdateRecurringOrderTemplateCommand(
        BigDecimal quantity, BigDecimal unitPrice, Frequency frequency, Short dayOfWeek, String memo) {
}
