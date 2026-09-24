package com.oakebase.sales.internal.service;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Mirrors {@code purchasing.PurchasingMetrics}. One counter per document type, tagged rather than
 * one metric name per type. Called once per genuine execution, from inside each service's
 * {@code doXxx} method — never from the {@code IdempotencyGuard}-wrapped public method, so a
 * replayed request is never double-counted.
 *
 * <p>The increment is deferred to commit. Counting at the call site over-counted whenever a later
 * step in the same transaction failed — a quick sale refused at confirm or invoice rolled its order
 * and delivery back, but their counters had already moved (module-auditor, sixth pass).
 */
@Component
class SalesMetrics {

    private final MeterRegistry registry;

    SalesMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    void documentPosted(String documentType) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            increment(documentType);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                increment(documentType);
            }
        });
    }

    private void increment(String documentType) {
        registry.counter("sales.document.posted", "type", documentType).increment();
    }
}
