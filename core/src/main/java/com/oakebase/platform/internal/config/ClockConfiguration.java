package com.oakebase.platform.internal.config;

import com.oakebase.platform.internal.time.BusinessDateProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * The time source for rules about "now" (core plan 27). One bean, so a test that needs a fixed time replaces one thing.
 * Other {@code Instant.now()} call sites are untouched - a rule about "now" takes this clock; nothing is refactored onto
 * it for its own sake.
 */
@Configuration
@EnableConfigurationProperties(BusinessDateProperties.class)
class ClockConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
