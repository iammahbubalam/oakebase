package com.oakebase.sales.internal.web.view;

import com.oakebase.sales.api.type.DeliverySlotKind;
import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record DeliverySlotResponse(DeliverySlotKind kind, @Nullable Short weekday, @Nullable Short monthDay,
                                   @Nullable LocalDate onDate, UUID productId, Code productCode, String productName, UUID uomId, Code uomCode, BigDecimal quantity) {
}
