package com.oakebase.sales.internal.service.command;

import com.oakebase.sales.api.type.DeliverySlotKind;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** One slot of a delivery template; only the day field {@code kind} needs is set (plan 16). */
public record DeliverySlotCommand(DeliverySlotKind kind, Short weekday, Short monthDay,
                                  LocalDate onDate, UUID productId, UUID uomId, BigDecimal quantity) {
}
