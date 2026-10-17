package com.oakebase.customer.internal.service.command;

import com.oakebase.customer.api.type.GeoPointSource;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;

/** A map point to save on a customer address (core plan 31). Range and the (0, 0) mistake are checked by the domain. */
public record SetAddressPointCommand(
        BigDecimal latitude,
        BigDecimal longitude,
        GeoPointSource source,
        @Nullable BigDecimal accuracyMeters) {
}
