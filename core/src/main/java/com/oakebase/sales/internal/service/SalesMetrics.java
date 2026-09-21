package com.oakebase.sales.internal.service;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Mirrors {@code purchasing.PurchasingMetrics} exactly. One counter per document type, tagged
 * rather than one metric name per type. Called once per genuine execution, from inside each
 * service's {@code doXxx} method, after every write for that command has succeeded — never from the
 * {@code IdempotencyGuard}-wrapped public method, so a replayed request is never double-counted.
 */
@Component
class SalesMetrics {

    private final MeterRegistry registry;

    SalesMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    void documentPosted(String documentType) {
        registry.counter("sales.document.posted", "type", documentType).increment();
    }
}
