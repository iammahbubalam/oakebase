package com.oakebase.sales.internal.domain;

import com.oakebase.sales.api.type.DeliverySlotKind;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** One slot to build into a {@link RecurringOrderTemplate}: what, how much, and when. Only the day
 *  field {@code kind} needs may be set — {@link RecurringOrderTemplateSlot} refuses anything else. */
public record DeliverySlotSpec(DeliverySlotKind kind, Short weekday, Short monthDay, LocalDate onDate,
                               UUID productId, UUID uomId, BigDecimal quantity) {
}
