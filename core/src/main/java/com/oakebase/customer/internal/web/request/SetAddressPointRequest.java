package com.oakebase.customer.internal.web.request;

import com.oakebase.customer.api.type.GeoPointSource;
import com.oakebase.customer.internal.service.command.SetAddressPointCommand;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * A customer address's place on the map (core plan 31). Latitude and longitude are decimal degrees; a phone's
 * fifteen decimals are rounded to six (about a tenth of a metre). Whether the numbers are possible is the domain's
 * answer ({@code CUSTOMER.GEO_POINT_INVALID}), so a bad value is one error code however it arrives.
 */
public record SetAddressPointRequest(
        // Bounded in digits at the door, like every decimal request here: a phone sends about fifteen decimals, nobody sends
        // an exponent. The domain still decides whether the number is a possible place.
        @NotNull @Digits(integer = 4, fraction = 20) BigDecimal latitude,
        @NotNull @Digits(integer = 4, fraction = 20) BigDecimal longitude,
        @NotNull GeoPointSource source,
        @Digits(integer = 6, fraction = 10) BigDecimal accuracyMeters) {

    public SetAddressPointCommand toCommand() {
        return new SetAddressPointCommand(latitude, longitude, source, accuracyMeters);
    }
}
