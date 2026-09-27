package com.oakebase.platform.internal.config;

import com.fasterxml.jackson.annotation.JsonFormat;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.StreamWriteFeature;

import java.math.BigDecimal;

/**
 * Every {@link BigDecimal} — every money amount and every quantity — is written as a JSON string,
 * {@code "375.0000"}, never a JSON number (core plan 19f.1).
 *
 * <p>A JSON number is read by every browser as an IEEE-754 double, exact to about 15–16 significant
 * digits. {@code NUMERIC(19,4)} holds 19, so a large enough amount would be silently rounded by the
 * client before any code saw it, and {@code 0.1 + 0.2} arithmetic would creep into anything that
 * forgot to reach for a decimal library. A string cannot be mistaken for a float: the client must
 * parse it on purpose. This is the convention of payment and ledger APIs generally (PayPal's
 * {@code "value": "10.00"}, OData's {@code IEEE754Compatible} decimals).
 *
 * <p>Plain notation always — {@code "1000.0000"}, never {@code "1.0000E+3"}. Requests may send either
 * a string or a number; Jackson reads both into a {@code BigDecimal} exactly, since the parse happens
 * here, not in a browser. The OpenAPI side of the same rule is in {@link RecordSchemaConverter}.
 */
@Configuration
class DecimalJsonConfig {

    @Bean
    JsonMapperBuilderCustomizer decimalsAsStrings() {
        return builder -> builder
                .withConfigOverride(BigDecimal.class,
                        override -> override.setFormat(JsonFormat.Value.forShape(JsonFormat.Shape.STRING)))
                .enable(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN);
    }
}
