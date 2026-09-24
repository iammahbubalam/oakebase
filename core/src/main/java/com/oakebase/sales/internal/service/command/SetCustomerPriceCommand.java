package com.oakebase.sales.internal.service.command;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** @param effectiveFrom when the price starts to apply; {@code null} means now */
public record SetCustomerPriceCommand(UUID organizationId, UUID customerId, UUID productId, UUID uomId,
                                      BigDecimal unitPrice, Instant effectiveFrom) {
}
