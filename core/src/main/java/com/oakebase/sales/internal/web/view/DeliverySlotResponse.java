package com.oakebase.sales.internal.web.view;

import com.oakebase.sales.api.type.DeliverySlotKind;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record DeliverySlotResponse(UUID id, DeliverySlotKind kind, Short weekday, Short monthDay,
                                   LocalDate onDate, UUID productId, UUID uomId, BigDecimal quantity) {
}
