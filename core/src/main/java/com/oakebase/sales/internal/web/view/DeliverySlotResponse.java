package com.oakebase.sales.internal.web.view;

import org.jspecify.annotations.Nullable;
import com.oakebase.sales.api.type.DeliverySlotKind;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record DeliverySlotResponse(DeliverySlotKind kind, @Nullable Short weekday, @Nullable Short monthDay,
                                   @Nullable LocalDate onDate, UUID productId, UUID uomId, BigDecimal quantity) {
}
