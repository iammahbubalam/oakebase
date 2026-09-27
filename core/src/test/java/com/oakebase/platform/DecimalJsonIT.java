package com.oakebase.platform;

import com.oakebase.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Core plan 19f.1: every {@code BigDecimal} leaves as a plain JSON string and arrives from either a
 * string or a number, exactly — checked on the mapper Spring MVC itself uses.
 */
@DisplayName("decimals in JSON")
class DecimalJsonIT extends AbstractIntegrationTest {

    record Amount(BigDecimal value) {
    }

    @Autowired
    private ObjectMapper json;

    @Test
    @DisplayName("written as a plain string: exact past a double's 15-16 digits, never exponent notation")
    void writesPlainStrings() {
        // 19 significant digits, NUMERIC(19,4)'s full width: a JSON number would reach a browser as
        // 1000000000000000.0 — the last digits gone before any code saw them.
        assertThat(json.writeValueAsString(new Amount(new BigDecimal("999999999999999.9999"))))
                .isEqualTo("{\"value\":\"999999999999999.9999\"}");
        assertThat(json.writeValueAsString(new Amount(new BigDecimal("1E+3"))))
                .isEqualTo("{\"value\":\"1000\"}");
        assertThat(json.writeValueAsString(new Amount(new BigDecimal("-5.2500"))))
                .isEqualTo("{\"value\":\"-5.2500\"}");
    }

    @Test
    @DisplayName("read from a string or a number, exactly")
    void readsBoth() {
        assertThat(json.readValue("{\"value\":\"999999999999999.9999\"}", Amount.class).value())
                .isEqualTo(new BigDecimal("999999999999999.9999"));
        assertThat(json.readValue("{\"value\":375.25}", Amount.class).value())
                .isEqualTo(new BigDecimal("375.25"));
    }
}
