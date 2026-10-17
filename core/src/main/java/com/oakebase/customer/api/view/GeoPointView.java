package com.oakebase.customer.api.view;

import com.oakebase.customer.api.type.GeoPointSource;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * A customer address's place on the map (core plan 31): decimal degrees (a string on the wire, never a floating
 * point number), how it was captured, how accurate the phone said it was, and who told the system and when.
 *
 * @param accuracyMeters the radius the phone reported, or {@code null} when the point was typed, picked or pasted
 * @param setAt          when the system was told (server time), not when the shop was visited
 * @param setBy          the principal who set it; {@code null} only for a point written by a process with no caller
 */
public record GeoPointView(
        BigDecimal latitude,
        BigDecimal longitude,
        GeoPointSource source,
        @Nullable BigDecimal accuracyMeters,
        Instant setAt,
        @Nullable UUID setBy) {
}
