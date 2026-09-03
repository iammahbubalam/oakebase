package com.oakebase.catalog.internal.service.command;

import java.math.BigDecimal;
import java.util.UUID;

/** {@code productId} is not here — it is the service method's own parameter, never duplicated. */
public record CreateUomConversionCommand(UUID fromUomId, UUID toUomId, BigDecimal factor) {
}
