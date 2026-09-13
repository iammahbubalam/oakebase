package com.oakebase.catalog.internal.service.command;

import java.math.BigDecimal;
import java.util.UUID;

public record SetPriceCommand(UUID organizationId, BigDecimal price) {
}
