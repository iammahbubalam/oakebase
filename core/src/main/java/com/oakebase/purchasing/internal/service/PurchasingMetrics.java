package com.oakebase.purchasing.internal.service;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * The first {@code MeterRegistry} use anywhere in this codebase — {@code micrometer-tracing-bridge-otel}
 * has been on the classpath since Phase 0, but nothing posted a metric with it until this module.
 * Every posting site in {@code purchasing} is a business decision (an order placed, stock received,
 * a bill recorded, money paid) that a real operator would want a count of; one counter per document
 * type, tagged rather than one metric name per type, keeps this a single dashboard query away from
 * "how many of each did we post today."
 *
 * <p>Called once per genuine execution, from inside each service's {@code doXxx} method, after every
 * write for that command has succeeded — never from the {@code IdempotencyGuard}-wrapped public
 * method, so a replayed request (which never re-runs {@code doXxx}) is never double-counted.
 */
@Component
class PurchasingMetrics {

    private final MeterRegistry registry;

    PurchasingMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    void documentPosted(String documentType) {
        registry.counter("purchasing.document.posted", "type", documentType).increment();
    }
}
